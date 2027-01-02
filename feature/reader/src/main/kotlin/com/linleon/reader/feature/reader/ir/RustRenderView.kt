package com.linleon.reader.feature.reader.ir

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsIgnoringVisibility
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsIgnoringVisibility
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.text
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.composables.icons.lucide.BookOpen
import com.composables.icons.lucide.Copy
import com.composables.icons.lucide.Highlighter
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Pencil
import com.composables.icons.lucide.X
import com.linleon.reader.core.ui.components.LocalQuietGlassEnabled
import com.linleon.reader.core.ui.components.quietGlassBackground
import com.linleon.reader.core.ui.theme.ReaderThemeResolver
import com.linleon.reader.feature.reader.computeReaderFooterReservePx
import com.linleon.reader.feature.reader.pageturn.LocalOnPageMediaLoaded
import com.linleon.reader.feature.reader.style.readerBackgroundTexture
import com.linleon.reader.model.ReaderSettings
import com.linleon.reader.model.ReaderThemePreset
import com.linleon.reader.model.ReadingMode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.nio.ByteBuffer
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import com.linleon.reader.core.ui.R as UiR

/**
 * Sentinel passed to [RustRenderView.initialPageIndex] (and emitted by [RustRenderView]'s
 * `onChapterStep` callback on backward chapter swipes) meaning "land on the last page of the
 * target chapter once its page count is known".
 */
const val RUST_LAST_PAGE_SENTINEL = -1

/**
 * Resolves a requested [initialPageIndex] (including [RUST_LAST_PAGE_SENTINEL]) against
 * [pageCount], always returning a valid index in `0 until pageCount` (or `0` when empty).
 */
internal fun resolveRustTargetPage(
    initialPageIndex: Int,
    pageCount: Int,
): Int {
    if (pageCount <= 0) return 0
    if (initialPageIndex == RUST_LAST_PAGE_SENTINEL) return pageCount - 1
    return initialPageIndex.coerceIn(0, pageCount - 1)
}

/**
 * Detects whether [text] is predominantly right-to-left (Arabic/Hebrew) script.
 */
internal fun isRtlScriptText(text: String): Boolean {
    var rtlCount = 0
    var ltrCount = 0
    for (ch in text) {
        when (Character.getDirectionality(ch)) {
            Character.DIRECTIONALITY_RIGHT_TO_LEFT,
            Character.DIRECTIONALITY_RIGHT_TO_LEFT_ARABIC,
            -> rtlCount++
            Character.DIRECTIONALITY_LEFT_TO_RIGHT -> ltrCount++
        }
    }
    return rtlCount > 0 && rtlCount >= ltrCount
}

/**
 * Snapshot of the previously visible page kept on screen during chapter/layout transitions until
 * the target page of the new layout finishes rendering, preventing blank flashes.
 */
internal data class RustHeldPageSnapshot(
    val displayList: RustDisplayList?,
    val bitmap: Bitmap?,
) {
    val hasContent: Boolean
        get() = displayList != null || (bitmap != null && !bitmap.isRecycled)
}

/**
 * Text overlay span passed into the Rust page engine for highlights, underlines, TTS, or search.
 */
data class RustOverlaySpan(
    val blockIndex: Int,
    val startChar: Int,
    val endChar: Int,
    val argb: Int,
    val kind: Byte = 0, // 0=highlight, 1=underline, 2=tts, 3=search
)

private const val BASE_BODY_FONT_SP = 17f
private const val LEFT_TAP_ZONE_FRACTION = 0.28f
private const val RIGHT_TAP_ZONE_FRACTION = 0.72f
private const val MAX_CACHED_PAGES = 5
private const val PREFETCH_RADIUS = 2
private const val CHAPTER_SWIPE_THRESHOLD_DP = 76f
private const val SELECTION_PILL_HEIGHT_DP = 44f
private const val SELECTION_PILL_EST_WIDTH_DP = 328f
private const val SELECTION_PILL_MARGIN_DP = 10f
private const val SELECTION_HANDLE_DROP_DP = 20f
private const val SELECTION_HANDLE_TOUCH_DP = 44f
private const val SELECTION_HANDLE_TIP_TOP_DP = 4f
private const val SELECTION_HANDLE_TIP_EDGE_DP = 12f
private const val SELECTION_STEM_STROKE_DP = 2f

private data class RustLayoutKey(
    val bookHandle: Long,
    val chapterIndex: Int,
    val widthPx: Int,
    val heightPx: Int,
    val padLeftPx: Float,
    val padTopPx: Float,
    val padRightPx: Float,
    val padBottomPx: Float,
    val fontSizePx: Float,
    val lineHeightMult: Float,
    val paragraphGapPx: Float,
    val headingScale: Float,
    val bgArgb: Int,
    val inkArgb: Int,
    val accentArgb: Int,
    val firstLineIndentCjk: Boolean,
    val chapterPageBreak: Boolean,
    val isDark: Boolean,
    val verticalMode: Boolean,
)

private data class RustBookPageCountKey(
    val bookHandle: Long,
    val widthPx: Int,
    val heightPx: Int,
    val padLeftPx: Float,
    val padTopPx: Float,
    val padRightPx: Float,
    val padBottomPx: Float,
    val fontSizePx: Float,
    val lineHeightMult: Float,
    val paragraphGapPx: Float,
    val headingScale: Float,
    val firstLineIndentCjk: Boolean,
    val chapterPageBreak: Boolean,
    val verticalMode: Boolean,
)

private data class ActiveRustSelection(
    val pageIndex: Int,
    val result: RustSelectionResult,
    val handles: RustSelectionHandles?,
    val showActions: Boolean,
)

/**
 * Imperative navigation controller allowing [ReaderScreen] actions (volume keys, tap zones,
 * auto-scroll, gaze-scroll, TOC, search, bookmarks, scrubber) to drive [RustRenderView].
 */
@Stable
class RustRenderNavigatorController {
    internal var onStepPage: ((Int) -> Unit)? = null
    internal var onJumpToPage: ((Int) -> Unit)? = null

    fun nextPage() {
        onStepPage?.invoke(1)
    }

    fun previousPage() {
        onStepPage?.invoke(-1)
    }

    fun goToPage(pageIndex: Int) {
        onJumpToPage?.invoke(pageIndex)
    }
}

/**
 * Experimental Compose viewport rendering Rust pages via hardware RBDL display lists (with RGBA fallback).
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun RustRenderView(
    bookHandle: Long,
    chapterIndex: Int,
    chapterCount: Int,
    settings: ReaderSettings,
    palette: ReaderThemePreset,
    overlays: List<RustOverlaySpan> = emptyList(),
    initialPageIndex: Int = 0,
    onToggleOverlay: () -> Unit = {},
    onLinkTap: (href: String, isFootnote: Boolean, text: String) -> Unit = { _, _, _ -> },
    onPageChanged: (chapterIndex: Int, pageIndex: Int, pageCount: Int) -> Unit = { _, _, _ -> },
    onChapterStep: (delta: Int, targetPage: Int) -> Unit = { _, _ -> },
    onCopySelection: (String) -> Unit = {},
    onDefineSelection: (String) -> Unit = {},
    onHighlightSelection: (blockIndex: Int, startChar: Int, endChar: Int, text: String) -> Unit = { _, _, _, _ -> },
    onNoteSelection: (blockIndex: Int, startChar: Int, endChar: Int, text: String) -> Unit = { _, _, _, _ -> },
    onBookPageCountsReady: (chapterPageCounts: IntArray, totalPages: Int) -> Unit = { _, _ -> },
    guideLineYPx: Float? = null,
    verticalMode: Boolean = false,
    isRtl: Boolean = false,
    bookCacheKey: String = "",
    navigator: RustRenderNavigatorController? = null,
    focusModeEnabled: Boolean = false,
    isTtsPlayerActive: Boolean = false,
    onPageTurnActiveChanged: ((Boolean) -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    val systemIsDark = isSystemInDarkTheme()
    val context = LocalContext.current
    val effectivePalette =
        remember(settings, palette, systemIsDark) {
            ReaderThemeResolver.resolve(
                settings =
                    settings.copy(
                        themePreset = palette,
                        followSystemTheme = false,
                        readerThemeMode = null,
                    ),
                systemIsDark = systemIsDark,
            )
        }
    val accentColor = MaterialTheme.colorScheme.primary
    val bgArgb = effectivePalette.backgroundColor.toArgb() and 0x00FFFFFF
    val inkArgb = effectivePalette.textColor.toArgb()
    val accentArgb = accentColor.toArgb()
    val isDark = effectivePalette.isDark
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()

    val currentOnToggleOverlay by rememberUpdatedState(onToggleOverlay)
    val currentOnLinkTap by rememberUpdatedState(onLinkTap)
    val currentOnPageChanged by rememberUpdatedState(onPageChanged)
    val currentOnChapterStep by rememberUpdatedState(onChapterStep)
    val currentOnCopySelection by rememberUpdatedState(onCopySelection)
    val currentOnDefineSelection by rememberUpdatedState(onDefineSelection)
    val currentOnHighlightSelection by rememberUpdatedState(onHighlightSelection)
    val currentOnNoteSelection by rememberUpdatedState(onNoteSelection)
    val currentOnBookPageCountsReady by rememberUpdatedState(onBookPageCountsReady)

    val hideStatusBar = settings.hideReaderStatusBar || focusModeEnabled
    val hideNavBar = settings.hideReaderNavigationBar || focusModeEnabled
    val topInsets =
        if (hideStatusBar) {
            WindowInsets.displayCutout
        } else {
            WindowInsets.statusBarsIgnoringVisibility.union(WindowInsets.displayCutout)
        }
    val readerInsets =
        if (hideNavBar) {
            topInsets
        } else {
            topInsets.union(WindowInsets.navigationBarsIgnoringVisibility)
        }
    val footerReservePx =
        computeReaderFooterReservePx(
            settings = settings,
            focusModeEnabled = focusModeEnabled,
            isTtsPlayerActive = isTtsPlayerActive,
            density = density,
        )

    BoxWithConstraints(
        modifier =
            modifier
                .fillMaxSize()
                .readerBackgroundTexture(
                    baseColor = effectivePalette.backgroundColor,
                    texture = settings.backgroundTexture,
                    intensity = settings.sanitizedTextureIntensity,
                    isDark = isDark,
                    customTexture = settings.activeCustomTexture,
                    textureScale = settings.sanitizedTextureScale,
                ),
    ) {
        val widthPx = with(density) { maxWidth.toPx().roundToInt().coerceAtLeast(1) }
        val heightPx = with(density) { maxHeight.toPx().roundToInt().coerceAtLeast(1) }
        val pageHeightDp = maxHeight
        val insetLeftPx = readerInsets.getLeft(density, LayoutDirection.Ltr).toFloat()
        val insetRightPx = readerInsets.getRight(density, LayoutDirection.Ltr).toFloat()
        val insetTopPx = readerInsets.getTop(density).toFloat()
        val insetBottomPx = readerInsets.getBottom(density).toFloat()
        val horizontalMarginPx = with(density) { settings.sanitizedHorizontalMarginDp.dp.toPx() }
        val verticalMarginPx = with(density) { settings.sanitizedVerticalMarginDp.dp.toPx() }
        val padLeftPx = horizontalMarginPx + insetLeftPx
        val padRightPx = horizontalMarginPx + insetRightPx
        val padTopPx = verticalMarginPx + insetTopPx
        val padBottomPx = verticalMarginPx + insetBottomPx + footerReservePx
        val fontSizePx =
            with(density) {
                (BASE_BODY_FONT_SP * settings.sanitizedFontSizeScale).sp.toPx().coerceAtLeast(12f)
            }
        val paragraphGapPx = fontSizePx * settings.sanitizedParagraphSpacingEm
        val lineHeightMult = settings.sanitizedLineHeight
        val headingScale = settings.sanitizedHeadingSizeScale
        val chapterSwipeThresholdPx = with(density) { CHAPTER_SWIPE_THRESHOLD_DP.dp.toPx() }

        val layoutKey =
            remember(
                bookHandle,
                chapterIndex,
                widthPx,
                heightPx,
                padLeftPx,
                padTopPx,
                padRightPx,
                padBottomPx,
                fontSizePx,
                lineHeightMult,
                paragraphGapPx,
                headingScale,
                bgArgb,
                inkArgb,
                accentArgb,
                settings.txtFirstLineIndentCjk,
                settings.txtChapterPageBreak,
                isDark,
                verticalMode,
            ) {
                RustLayoutKey(
                    bookHandle = bookHandle,
                    chapterIndex = chapterIndex,
                    widthPx = widthPx,
                    heightPx = heightPx,
                    padLeftPx = padLeftPx,
                    padTopPx = padTopPx,
                    padRightPx = padRightPx,
                    padBottomPx = padBottomPx,
                    fontSizePx = fontSizePx,
                    lineHeightMult = lineHeightMult,
                    paragraphGapPx = paragraphGapPx,
                    headingScale = headingScale,
                    bgArgb = bgArgb,
                    inkArgb = inkArgb,
                    accentArgb = accentArgb,
                    firstLineIndentCjk = settings.txtFirstLineIndentCjk,
                    chapterPageBreak = settings.txtChapterPageBreak,
                    isDark = isDark,
                    verticalMode = verticalMode,
                )
            }

        val bookPageCountKey =
            remember(
                bookHandle,
                widthPx,
                heightPx,
                padLeftPx,
                padTopPx,
                padRightPx,
                padBottomPx,
                fontSizePx,
                lineHeightMult,
                paragraphGapPx,
                headingScale,
                settings.txtFirstLineIndentCjk,
                settings.txtChapterPageBreak,
                verticalMode,
            ) {
                RustBookPageCountKey(
                    bookHandle = bookHandle,
                    widthPx = widthPx,
                    heightPx = heightPx,
                    padLeftPx = padLeftPx,
                    padTopPx = padTopPx,
                    padRightPx = padRightPx,
                    padBottomPx = padBottomPx,
                    fontSizePx = fontSizePx,
                    lineHeightMult = lineHeightMult,
                    paragraphGapPx = paragraphGapPx,
                    headingScale = headingScale,
                    firstLineIndentCjk = settings.txtFirstLineIndentCjk,
                    chapterPageBreak = settings.txtChapterPageBreak,
                    verticalMode = verticalMode,
                )
            }

        val diskCacheKey =
            remember(bookCacheKey, bookPageCountKey) {
                if (bookCacheKey.isBlank()) {
                    null
                } else {
                    RustPageCountCacheKey(
                        bookId = bookCacheKey,
                        widthPx = bookPageCountKey.widthPx,
                        heightPx = bookPageCountKey.heightPx,
                        padLeftPx = bookPageCountKey.padLeftPx,
                        padTopPx = bookPageCountKey.padTopPx,
                        padRightPx = bookPageCountKey.padRightPx,
                        padBottomPx = bookPageCountKey.padBottomPx,
                        fontSizePx = bookPageCountKey.fontSizePx,
                        lineHeightMult = bookPageCountKey.lineHeightMult,
                        paragraphGapPx = bookPageCountKey.paragraphGapPx,
                        headingScale = bookPageCountKey.headingScale,
                        firstLineIndentCjk = bookPageCountKey.firstLineIndentCjk,
                        chapterPageBreak = bookPageCountKey.chapterPageBreak,
                        verticalMode = bookPageCountKey.verticalMode,
                    )
                }
            }

        val cachedDiskEntry =
            remember(diskCacheKey) {
                val key = diskCacheKey ?: return@remember null
                val counts = RustPageCountDiskCache.read(context, key) ?: return@remember null
                val prefixSums = IntArray(counts.size)
                var runningTotal = 0
                for (i in counts.indices) {
                    prefixSums[i] = runningTotal
                    runningTotal += counts[i].coerceAtLeast(0)
                }
                if (runningTotal > 0) {
                    Triple(counts, prefixSums, runningTotal)
                } else {
                    null
                }
            }

        var layoutHandle by remember { mutableLongStateOf(0L) }
        var layoutChapterIndex by remember { mutableIntStateOf(-1) }
        var syncedLayoutHandle by remember { mutableLongStateOf(0L) }
        var layoutIsVertical by remember { mutableStateOf(false) }
        var pageCount by remember { mutableIntStateOf(0) }
        var activePageIndex by remember { mutableIntStateOf(0) }
        var layoutFailed by remember { mutableStateOf(false) }
        var bookPagePrefixSums by remember(bookPageCountKey, cachedDiskEntry) {
            mutableStateOf(cachedDiskEntry?.second)
        }
        var bookTotalPages by remember(bookPageCountKey, cachedDiskEntry) {
            mutableIntStateOf(cachedDiskEntry?.third ?: 0)
        }
        var lastCountedKey by remember(bookPageCountKey, cachedDiskEntry) {
            mutableStateOf(if (cachedDiskEntry != null) bookPageCountKey else null)
        }
        val pageBitmaps = remember { mutableStateMapOf<Int, Bitmap>() }
        val pageDisplayLists = remember { mutableStateMapOf<Int, RustDisplayList>() }
        val pageImageBitmaps = remember(bookHandle) { mutableStateMapOf<String, Bitmap>() }
        val pagePlainTexts = remember { mutableStateMapOf<Int, String>() }
        val lruOrder = remember { ArrayDeque<Int>() }
        var heldPageSnapshot by remember { mutableStateOf<RustHeldPageSnapshot?>(null) }
        var renderedOverlays by remember { mutableStateOf<List<RustOverlaySpan>?>(null) }
        var activeSelection by remember { mutableStateOf<ActiveRustSelection?>(null) }
        var zoomedImage by remember { mutableStateOf<RustZoomedImage?>(null) }
        var inlinePinchSession by remember { mutableStateOf<RustInlinePinchSession?>(null) }
        var pinchSessionCounter by remember { mutableLongStateOf(0L) }

        LaunchedEffect(bookPageCountKey, diskCacheKey, cachedDiskEntry) {
            if (!RustRenderBridge.isAvailable || bookPageCountKey.bookHandle <= 0L) {
                bookPagePrefixSums = null
                bookTotalPages = 0
                lastCountedKey = null
                return@LaunchedEffect
            }
            if (cachedDiskEntry != null) {
                currentOnBookPageCountsReady(cachedDiskEntry.first, cachedDiskEntry.third)
                return@LaunchedEffect
            }
            if (lastCountedKey == bookPageCountKey && bookPagePrefixSums != null) {
                return@LaunchedEffect
            }
            val counts =
                withContext(Dispatchers.Default) {
                    if (bookPageCountKey.verticalMode) {
                        RustRenderBridge.countVerticalBookPages(
                            bookHandle = bookPageCountKey.bookHandle,
                            widthPx = bookPageCountKey.widthPx,
                            heightPx = bookPageCountKey.heightPx,
                            padLeftPx = bookPageCountKey.padLeftPx,
                            padTopPx = bookPageCountKey.padTopPx,
                            padRightPx = bookPageCountKey.padRightPx,
                            padBottomPx = bookPageCountKey.padBottomPx,
                            fontSizePx = bookPageCountKey.fontSizePx,
                            lineHeightMult = bookPageCountKey.lineHeightMult,
                            paragraphGapPx = bookPageCountKey.paragraphGapPx,
                            headingScale = bookPageCountKey.headingScale,
                            firstLineIndentCjk = bookPageCountKey.firstLineIndentCjk,
                            chapterPageBreak = bookPageCountKey.chapterPageBreak,
                        )
                    } else {
                        RustRenderBridge.countBookPages(
                            bookHandle = bookPageCountKey.bookHandle,
                            widthPx = bookPageCountKey.widthPx,
                            heightPx = bookPageCountKey.heightPx,
                            padLeftPx = bookPageCountKey.padLeftPx,
                            padTopPx = bookPageCountKey.padTopPx,
                            padRightPx = bookPageCountKey.padRightPx,
                            padBottomPx = bookPageCountKey.padBottomPx,
                            fontSizePx = bookPageCountKey.fontSizePx,
                            lineHeightMult = bookPageCountKey.lineHeightMult,
                            paragraphGapPx = bookPageCountKey.paragraphGapPx,
                            headingScale = bookPageCountKey.headingScale,
                            firstLineIndentCjk = bookPageCountKey.firstLineIndentCjk,
                            chapterPageBreak = bookPageCountKey.chapterPageBreak,
                        )
                    }
                }
            if (counts.isEmpty()) {
                bookPagePrefixSums = null
                bookTotalPages = 0
                lastCountedKey = bookPageCountKey
                return@LaunchedEffect
            }
            val prefixSums = IntArray(counts.size)
            var runningTotal = 0
            for (i in counts.indices) {
                prefixSums[i] = runningTotal
                runningTotal += counts[i].coerceAtLeast(0)
            }
            bookPagePrefixSums = prefixSums
            bookTotalPages = runningTotal
            lastCountedKey = bookPageCountKey
            if (runningTotal > 0) {
                currentOnBookPageCountsReady(counts, runningTotal)
                val keyToSave = diskCacheKey
                if (keyToSave != null) {
                    withContext(Dispatchers.IO) {
                        RustPageCountDiskCache.write(context, keyToSave, counts)
                    }
                }
            }
        }

        DisposableEffect(Unit) {
            onDispose {
                val oldHandle = layoutHandle
                val oldIsVertical = layoutIsVertical
                val oldHeldBitmap = heldPageSnapshot?.bitmap
                layoutHandle = 0L
                layoutChapterIndex = -1
                syncedLayoutHandle = 0L
                layoutIsVertical = false
                heldPageSnapshot = null
                pageBitmaps.values.forEach { bmp ->
                    if (!bmp.isRecycled) bmp.recycle()
                }
                pageBitmaps.clear()
                if (oldHeldBitmap != null && !oldHeldBitmap.isRecycled) {
                    oldHeldBitmap.recycle()
                }
                pageDisplayLists.clear()
                pageImageBitmaps.values.forEach { bmp ->
                    if (!bmp.isRecycled) bmp.recycle()
                }
                pageImageBitmaps.clear()
                pagePlainTexts.clear()
                lruOrder.clear()
                if (oldHandle > 0L) {
                    disposeRustLayout(oldHandle, oldIsVertical)
                }
            }
        }

        LaunchedEffect(layoutKey) {
            activeSelection = null
            if (!RustRenderBridge.isAvailable || layoutKey.bookHandle <= 0L) {
                val prev = layoutHandle
                val prevIsVertical = layoutIsVertical
                layoutHandle = 0L
                layoutChapterIndex = -1
                syncedLayoutHandle = 0L
                layoutIsVertical = false
                pageCount = 0
                layoutFailed = true
                if (prev > 0L) disposeRustLayout(prev, prevIsVertical)
                return@LaunchedEffect
            }
            layoutFailed = false
            val previousHandle = layoutHandle
            val previousIsVertical = layoutIsVertical
            val targetVertical = layoutKey.verticalMode

            val (newHandle, newCount) =
                withContext(Dispatchers.Default) {
                    val handle =
                        if (targetVertical) {
                            RustRenderBridge.layoutVerticalChapter(
                                bookHandle = layoutKey.bookHandle,
                                chapterIndex = layoutKey.chapterIndex,
                                widthPx = layoutKey.widthPx,
                                heightPx = layoutKey.heightPx,
                                padLeftPx = layoutKey.padLeftPx,
                                padTopPx = layoutKey.padTopPx,
                                padRightPx = layoutKey.padRightPx,
                                padBottomPx = layoutKey.padBottomPx,
                                fontSizePx = layoutKey.fontSizePx,
                                lineHeightMult = layoutKey.lineHeightMult,
                                paragraphGapPx = layoutKey.paragraphGapPx,
                                headingScale = layoutKey.headingScale,
                                bgArgb = layoutKey.bgArgb,
                                inkArgb = layoutKey.inkArgb,
                                accentArgb = layoutKey.accentArgb,
                                firstLineIndentCjk = layoutKey.firstLineIndentCjk,
                                chapterPageBreak = layoutKey.chapterPageBreak,
                                isDark = layoutKey.isDark,
                            )
                        } else {
                            RustRenderBridge.layoutChapter(
                                bookHandle = layoutKey.bookHandle,
                                chapterIndex = layoutKey.chapterIndex,
                                widthPx = layoutKey.widthPx,
                                heightPx = layoutKey.heightPx,
                                padLeftPx = layoutKey.padLeftPx,
                                padTopPx = layoutKey.padTopPx,
                                padRightPx = layoutKey.padRightPx,
                                padBottomPx = layoutKey.padBottomPx,
                                fontSizePx = layoutKey.fontSizePx,
                                lineHeightMult = layoutKey.lineHeightMult,
                                paragraphGapPx = layoutKey.paragraphGapPx,
                                headingScale = layoutKey.headingScale,
                                bgArgb = layoutKey.bgArgb,
                                inkArgb = layoutKey.inkArgb,
                                accentArgb = layoutKey.accentArgb,
                                firstLineIndentCjk = layoutKey.firstLineIndentCjk,
                                chapterPageBreak = layoutKey.chapterPageBreak,
                                isDark = layoutKey.isDark,
                            )
                        }
                    val count =
                        if (handle > 0L) {
                            if (targetVertical) {
                                RustRenderBridge.getVerticalPageCount(handle)
                            } else {
                                RustRenderBridge.getPageCount(handle)
                            }
                        } else {
                            0
                        }
                    handle to count
                }

            // Bug 2 fix: snapshot the currently visible page before clearing caches so it remains
            // on screen until the new chapter's target page finishes rendering.
            val currentVisibleDisplayList = pageDisplayLists[activePageIndex]
            val currentVisibleBitmap = pageBitmaps[activePageIndex]?.takeIf { !it.isRecycled }
            val previousHeldBitmap = heldPageSnapshot?.bitmap
            val newSnapshot =
                if (currentVisibleDisplayList != null || currentVisibleBitmap != null) {
                    RustHeldPageSnapshot(
                        displayList = currentVisibleDisplayList,
                        bitmap = currentVisibleBitmap,
                    )
                } else {
                    heldPageSnapshot?.takeIf { it.hasContent }
                }
            heldPageSnapshot = newSnapshot

            val keptHeldBitmap = newSnapshot?.bitmap
            val previousBitmaps =
                buildList {
                    pageBitmaps.values.forEach { bmp ->
                        if (bmp !== keptHeldBitmap) add(bmp)
                    }
                    if (previousHeldBitmap != null && previousHeldBitmap !== keptHeldBitmap) {
                        add(previousHeldBitmap)
                    }
                }

            pageBitmaps.clear()
            pageDisplayLists.clear()
            pagePlainTexts.clear()
            lruOrder.clear()
            layoutHandle = newHandle
            layoutChapterIndex = layoutKey.chapterIndex
            layoutIsVertical = targetVertical
            pageCount = newCount
            layoutFailed = newHandle <= 0L || newCount <= 0

            if (previousHandle > 0L && (previousHandle != newHandle || previousIsVertical != targetVertical)) {
                disposeRustLayout(previousHandle, previousIsVertical)
            }
            if (previousBitmaps.isNotEmpty()) {
                withFrameNanos { }
                previousBitmaps.forEach { bmp ->
                    if (!bmp.isRecycled && bmp !== heldPageSnapshot?.bitmap && bmp !in pageBitmaps.values) {
                        bmp.recycle()
                    }
                }
            }
        }

        // Prefetch page 0 plain text when layout changes so RTL detection is available immediately.
        LaunchedEffect(layoutHandle, layoutIsVertical, pageCount) {
            if (layoutHandle <= 0L || pageCount <= 0 || pagePlainTexts.containsKey(0)) {
                return@LaunchedEffect
            }
            val handleSnapshot = layoutHandle
            val isVertSnapshot = layoutIsVertical
            val plainText =
                withContext(Dispatchers.Default) {
                    if (isVertSnapshot) {
                        RustRenderBridge.getVerticalPagePlainText(handleSnapshot, 0)
                    } else {
                        RustRenderBridge.getPagePlainText(handleSnapshot, 0)
                    }
                }
            if (layoutHandle == handleSnapshot &&
                layoutIsVertical == isVertSnapshot &&
                plainText.isNotEmpty()
            ) {
                pagePlainTexts[0] = plainText
            }
        }

        // Bug 1 fix: guard onPageChanged until layoutChapterIndex matches chapterIndex AND the
        // active viewport has completed its initial scrollToPage/scrollToItem sync for layoutHandle.
        LaunchedEffect(
            layoutHandle,
            layoutChapterIndex,
            syncedLayoutHandle,
            layoutIsVertical,
            pageCount,
            activePageIndex,
            chapterIndex,
        ) {
            if (layoutHandle > 0L &&
                pageCount > 0 &&
                layoutChapterIndex == chapterIndex &&
                syncedLayoutHandle == layoutHandle
            ) {
                val idx = activePageIndex.coerceIn(0, pageCount - 1)
                currentOnPageChanged(chapterIndex, idx, pageCount)
                if (activeSelection?.pageIndex != idx) {
                    activeSelection = null
                }
                if (!pagePlainTexts.containsKey(idx)) {
                    val handleSnapshot = layoutHandle
                    val isVertSnapshot = layoutIsVertical
                    val plainText =
                        withContext(Dispatchers.Default) {
                            if (isVertSnapshot) {
                                RustRenderBridge.getVerticalPagePlainText(handleSnapshot, idx)
                            } else {
                                RustRenderBridge.getPagePlainText(handleSnapshot, idx)
                            }
                        }
                    if (layoutHandle == handleSnapshot &&
                        layoutIsVertical == isVertSnapshot &&
                        plainText.isNotEmpty()
                    ) {
                        pagePlainTexts[idx] = plainText
                    }
                }
            }
        }

        // Async page renderer + LRU cache (current +/- 2 pages, capped at MAX_CACHED_PAGES)
        val overlaySnapshot = remember(overlays) { overlays.toList() }
        val bookHandleSnapshot = layoutKey.bookHandle
        LaunchedEffect(
            bookHandleSnapshot,
            layoutHandle,
            layoutIsVertical,
            pageCount,
            activePageIndex,
            overlaySnapshot,
        ) {
            if (layoutHandle <= 0L || pageCount <= 0) return@LaunchedEffect
            val handleSnapshot = layoutHandle
            val isVertSnapshot = layoutIsVertical
            val center = activePageIndex.coerceIn(0, pageCount - 1)
            val toRecycle = mutableListOf<Bitmap>()
            if (renderedOverlays != overlaySnapshot) {
                renderedOverlays = overlaySnapshot
                if (pageBitmaps.isNotEmpty() || pageDisplayLists.isNotEmpty()) {
                    toRecycle.addAll(pageBitmaps.values)
                    pageBitmaps.clear()
                    pageDisplayLists.clear()
                    lruOrder.clear()
                }
            }
            val targets =
                buildList {
                    add(center)
                    for (offset in 1..PREFETCH_RADIUS) {
                        if (center + offset < pageCount) add(center + offset)
                        if (center - offset >= 0) add(center - offset)
                    }
                }
            for (pageIdx in targets) {
                if (pageDisplayLists.containsKey(pageIdx) || pageBitmaps.containsKey(pageIdx)) {
                    lruOrder.remove(pageIdx)
                    lruOrder.addLast(pageIdx)
                    if (pageIdx == center && heldPageSnapshot != null) {
                        heldPageSnapshot?.bitmap?.let { toRecycle.add(it) }
                        heldPageSnapshot = null
                    }
                    continue
                }
                if (!isVertSnapshot) {
                    val displayList =
                        withContext(Dispatchers.Default) {
                            val raw =
                                RustRenderBridge.renderPageDisplayList(
                                    layoutHandle = handleSnapshot,
                                    pageIndex = pageIdx,
                                    overlays = overlaySnapshot,
                                )
                            parseRustDisplayList(raw)
                        }
                    if (displayList != null) {
                        if (layoutHandle != handleSnapshot || layoutIsVertical != isVertSnapshot) {
                            return@LaunchedEffect
                        }
                        val imageRefs =
                            displayList.commands
                                .filterIsInstance<RustDisplayCommand.DrawImageRef>()
                                .map { it.resourcePath }
                                .distinct()
                                .filter { it.isNotEmpty() && !pageImageBitmaps.containsKey(it) }
                        if (imageRefs.isNotEmpty() && bookHandleSnapshot > 0L) {
                            val decodedImages =
                                withContext(Dispatchers.IO) {
                                    buildMap<String, Bitmap> {
                                        for (resPath in imageRefs) {
                                            val bytes =
                                                runCatching {
                                                    NativeBookIrBridge.nativeLoadResource(bookHandleSnapshot, resPath)
                                                }.getOrNull()
                                            if (bytes != null && bytes.isNotEmpty()) {
                                                BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.let { bmp ->
                                                    put(resPath, bmp)
                                                }
                                            }
                                        }
                                    }
                                }
                            if (layoutHandle == handleSnapshot && layoutIsVertical == isVertSnapshot) {
                                pageImageBitmaps.putAll(decodedImages)
                            } else {
                                decodedImages.values.forEach { if (!it.isRecycled) it.recycle() }
                                return@LaunchedEffect
                            }
                        }
                        pageDisplayLists[pageIdx] = displayList
                        if (pageIdx == center && heldPageSnapshot != null) {
                            heldPageSnapshot?.bitmap?.let { toRecycle.add(it) }
                            heldPageSnapshot = null
                        }
                        lruOrder.remove(pageIdx)
                        lruOrder.addLast(pageIdx)
                        while (lruOrder.size > MAX_CACHED_PAGES) {
                            val candidate =
                                lruOrder.firstOrNull { abs(it - center) > PREFETCH_RADIUS }
                                    ?: lruOrder.firstOrNull { it != center }
                                    ?: break
                            lruOrder.remove(candidate)
                            pageDisplayLists.remove(candidate)
                            pageBitmaps.remove(candidate)?.let { evicted ->
                                toRecycle.add(evicted)
                            }
                        }
                        continue
                    }
                }
                val bitmap =
                    withContext(Dispatchers.Default) {
                        val rgba =
                            if (isVertSnapshot) {
                                RustRenderBridge.renderVerticalPageRgba(
                                    layoutHandle = handleSnapshot,
                                    pageIndex = pageIdx,
                                    overlays = overlaySnapshot,
                                )
                            } else {
                                RustRenderBridge.renderPageRgbaWithBookImages(
                                    bookHandle = bookHandleSnapshot,
                                    layoutHandle = handleSnapshot,
                                    pageIndex = pageIdx,
                                    overlays = overlaySnapshot,
                                )
                            }
                        rgbaToBitmap(rgba, widthPx, heightPx)
                    } ?: continue
                if (layoutHandle != handleSnapshot || layoutIsVertical != isVertSnapshot) {
                    bitmap.recycle()
                    return@LaunchedEffect
                }
                pageBitmaps[pageIdx] = bitmap
                if (pageIdx == center && heldPageSnapshot != null) {
                    heldPageSnapshot?.bitmap?.let { toRecycle.add(it) }
                    heldPageSnapshot = null
                }
                lruOrder.remove(pageIdx)
                lruOrder.addLast(pageIdx)
                while (lruOrder.size > MAX_CACHED_PAGES) {
                    val candidate =
                        lruOrder.firstOrNull { abs(it - center) > PREFETCH_RADIUS }
                            ?: lruOrder.firstOrNull { it != center }
                            ?: break
                    lruOrder.remove(candidate)
                    pageDisplayLists.remove(candidate)
                    pageBitmaps.remove(candidate)?.let { evicted ->
                        toRecycle.add(evicted)
                    }
                }
            }
            if (toRecycle.isNotEmpty()) {
                withFrameNanos { }
                toRecycle.forEach { bmp ->
                    if (!bmp.isRecycled && bmp !== heldPageSnapshot?.bitmap && bmp !in pageBitmaps.values) {
                        bmp.recycle()
                    }
                }
            }
        }

        val detectedRtl =
            remember(pagePlainTexts[activePageIndex], pagePlainTexts[0]) {
                val sample = pagePlainTexts[activePageIndex] ?: pagePlainTexts[0].orEmpty()
                isRtlScriptText(sample)
            }
        val effectiveReverseLayout = verticalMode || isRtl || detectedRtl
        val selectedCustomFont =
            remember(settings.customFonts, settings.customFontId) {
                settings.customFontId?.let { id -> settings.customFonts.firstOrNull { it.id == id } }
            }
        val captureSignature =
            remember(
                layoutHandle,
                effectivePalette,
                settings,
                selectedCustomFont,
                overlaySnapshot,
                focusModeEnabled,
                isTtsPlayerActive,
                pageImageBitmaps.size,
            ) {
                listOf(
                    layoutHandle,
                    effectivePalette,
                    settings,
                    selectedCustomFont,
                    overlaySnapshot,
                    focusModeEnabled,
                    isTtsPlayerActive,
                    pageImageBitmaps.size,
                )
            }

        val renderRustPage: @Composable (
            pageIdx: Int,
            interactive: Boolean,
            turnPrev: () -> Unit,
            turnNext: () -> Unit,
        ) -> Unit = { pageIdx, interactive, turnPrev, turnNext ->
            val pageDisplayList = pageDisplayLists[pageIdx]
            val pageBitmap = pageBitmaps[pageIdx]
            val fallbackSnapshot = heldPageSnapshot?.takeIf { pageDisplayList == null && pageBitmap == null }
            val effectiveDisplayList = pageDisplayList ?: fallbackSnapshot?.displayList
            val effectiveBitmap = pageBitmap ?: fallbackSnapshot?.bitmap
            val pagePlainText = pagePlainTexts[pageIdx].orEmpty()
            val pageSelection =
                if (interactive) {
                    activeSelection?.takeIf { it.pageIndex == pageIdx }
                } else {
                    null
                }
            val onPageMediaLoaded = LocalOnPageMediaLoaded.current
            LaunchedEffect(pageDisplayList, pageBitmap, pageImageBitmaps.size) {
                if (pageDisplayList != null || pageBitmap != null) {
                    onPageMediaLoaded?.invoke()
                }
            }

            var dragStart by remember(layoutHandle, layoutIsVertical, pageIdx) {
                mutableStateOf(Offset.Zero)
            }
            var dragSeq by remember(layoutHandle, layoutIsVertical, pageIdx) {
                mutableIntStateOf(0)
            }
            var isDragging by remember(layoutHandle, layoutIsVertical, pageIdx) {
                mutableStateOf(false)
            }

            val interactiveModifier =
                if (interactive) {
                    Modifier
                        .semantics {
                            if (pagePlainText.isNotEmpty()) {
                                text = AnnotatedString(pagePlainText)
                            }
                        }.pointerInput(
                            layoutHandle,
                            layoutIsVertical,
                            effectiveReverseLayout,
                            pageIdx,
                            pageCount,
                            chapterIndex,
                            chapterCount,
                        ) {
                            detectTapGestures(
                                onDoubleTap = { tapOffset ->
                                    val dl = pageDisplayLists[pageIdx]
                                    val hitImg =
                                        dl?.hitTestImage(
                                            tapX = tapOffset.x,
                                            tapY = tapOffset.y,
                                            viewportWidthPx = size.width.toFloat(),
                                            viewportHeightPx = size.height.toFloat(),
                                        )
                                    if (hitImg != null) {
                                        activeSelection = null
                                        zoomedImage =
                                            RustZoomedImage(
                                                resourcePath = hitImg.resourcePath,
                                                previewBitmap = pageImageBitmaps[hitImg.resourcePath],
                                            )
                                    }
                                },
                                onTap = { tapOffset ->
                                    if (activeSelection != null) {
                                        activeSelection = null
                                        return@detectTapGestures
                                    }
                                    if (layoutHandle <= 0L) {
                                        currentOnToggleOverlay()
                                        return@detectTapGestures
                                    }
                                    val handleSnapshot = layoutHandle
                                    val isVertSnapshot = layoutIsVertical
                                    scope.launch {
                                        val hit =
                                            withContext(Dispatchers.Default) {
                                                if (isVertSnapshot) {
                                                    RustRenderBridge.hitTestVertical(
                                                        layoutHandle = handleSnapshot,
                                                        pageIndex = pageIdx,
                                                        x = tapOffset.x,
                                                        y = tapOffset.y,
                                                    )
                                                } else {
                                                    RustRenderBridge.hitTest(
                                                        layoutHandle = handleSnapshot,
                                                        pageIndex = pageIdx,
                                                        x = tapOffset.x,
                                                        y = tapOffset.y,
                                                    )
                                                }
                                            }
                                        if (hit.isInteractive) {
                                            currentOnLinkTap(hit.linkHref, hit.isFootnote, hit.text)
                                            return@launch
                                        }
                                        val dl = pageDisplayLists[pageIdx]
                                        val hitImg =
                                            dl?.hitTestImage(
                                                tapX = tapOffset.x,
                                                tapY = tapOffset.y,
                                                viewportWidthPx = size.width.toFloat(),
                                                viewportHeightPx = size.height.toFloat(),
                                            )
                                        if (hitImg != null) {
                                            zoomedImage =
                                                RustZoomedImage(
                                                    resourcePath = hitImg.resourcePath,
                                                    previewBitmap = pageImageBitmaps[hitImg.resourcePath],
                                                )
                                            return@launch
                                        }
                                        val fracX =
                                            if (size.width > 0) {
                                                tapOffset.x / size.width.toFloat()
                                            } else {
                                                0.5f
                                            }
                                        when {
                                            fracX < LEFT_TAP_ZONE_FRACTION ->
                                                if (effectiveReverseLayout) turnNext() else turnPrev()
                                            fracX > RIGHT_TAP_ZONE_FRACTION ->
                                                if (effectiveReverseLayout) turnPrev() else turnNext()
                                            else -> currentOnToggleOverlay()
                                        }
                                    }
                                },
                            )
                        }.pointerInput(layoutHandle, pageIdx) {
                            awaitEachGesture {
                                awaitFirstDown(requireUnconsumed = false)
                                var activeKey: Long? = null
                                var scale = 1f
                                var offset = Offset.Zero
                                while (true) {
                                    val event = awaitPointerEvent()
                                    val pressedCount = event.changes.count { it.pressed }
                                    if (pressedCount == 0) {
                                        if (activeKey != null) {
                                            val key = activeKey
                                            val settle =
                                                if (scale >= 1.25f) {
                                                    RustPinchSettleMode.EXPAND_TO_VIEWER
                                                } else {
                                                    RustPinchSettleMode.RETURN_TO_INLINE
                                                }
                                            inlinePinchSession =
                                                inlinePinchSession?.takeIf { it.key == key }?.copy(
                                                    settleMode = settle,
                                                )
                                        }
                                        break
                                    }
                                    if (pressedCount >= 2) {
                                        if (activeKey == null) {
                                            val centroid = event.calculateCentroid(useCurrent = true)
                                            val dl = pageDisplayLists[pageIdx]
                                            val hitImg =
                                                if (centroid != Offset.Unspecified) {
                                                    dl?.hitTestImage(
                                                        tapX = centroid.x,
                                                        tapY = centroid.y,
                                                        viewportWidthPx = size.width.toFloat(),
                                                        viewportHeightPx = size.height.toFloat(),
                                                        slopPx = 24f,
                                                    )
                                                } else {
                                                    null
                                                }
                                            val bmp = hitImg?.let { pageImageBitmaps[it.resourcePath] }
                                            if (dl != null && hitImg != null && bmp != null && !bmp.isRecycled &&
                                                dl.widthPx > 0f && dl.heightPx > 0f
                                            ) {
                                                val sx = size.width.toFloat() / dl.widthPx
                                                val sy = size.height.toFloat() / dl.heightPx
                                                val srcRect =
                                                    Rect(
                                                        left = hitImg.x * sx,
                                                        top = hitImg.y * sy,
                                                        right = (hitImg.x + hitImg.w) * sx,
                                                        bottom = (hitImg.y + hitImg.h) * sy,
                                                    )
                                                val key = ++pinchSessionCounter
                                                activeKey = key
                                                scale = 1f
                                                offset = Offset.Zero
                                                activeSelection = null
                                                inlinePinchSession =
                                                    RustInlinePinchSession(
                                                        key = key,
                                                        resourcePath = hitImg.resourcePath,
                                                        previewBitmap = bmp,
                                                        sourceRectPx = srcRect,
                                                    )
                                            }
                                        }
                                        val key = activeKey
                                        if (key != null) {
                                            val zoomChange = event.calculateZoom()
                                            val panChange = event.calculatePan()
                                            scale = (scale * zoomChange).coerceIn(0.85f, 4f)
                                            offset += panChange
                                            inlinePinchSession =
                                                inlinePinchSession?.takeIf { it.key == key }?.copy(
                                                    scale = scale,
                                                    offset = offset,
                                                )
                                            event.changes.forEach { it.consume() }
                                        }
                                    }
                                }
                            }
                        }.pointerInput(layoutHandle, layoutIsVertical, pageIdx) {
                            detectDragGesturesAfterLongPress(
                                onDragStart = { startOffset ->
                                    if (layoutHandle <= 0L) return@detectDragGesturesAfterLongPress
                                    val handleSnapshot = layoutHandle
                                    val isVertSnapshot = layoutIsVertical
                                    val seq = ++dragSeq
                                    isDragging = true
                                    dragStart = startOffset
                                    scope.launch {
                                        val (sel, handles) =
                                            withContext(Dispatchers.Default) {
                                                val s =
                                                    selectRustRange(
                                                        layoutHandle = handleSnapshot,
                                                        isVertical = isVertSnapshot,
                                                        pageIndex = pageIdx,
                                                        x1 = startOffset.x,
                                                        y1 = startOffset.y,
                                                        x2 = startOffset.x,
                                                        y2 = startOffset.y,
                                                    )
                                                val h =
                                                    fetchSelectionHandles(
                                                        handleSnapshot,
                                                        isVertSnapshot,
                                                        pageIdx,
                                                        s,
                                                    )
                                                s to h
                                            }
                                        if (seq != dragSeq ||
                                            layoutHandle != handleSnapshot ||
                                            layoutIsVertical != isVertSnapshot
                                        ) {
                                            return@launch
                                        }
                                        activeSelection =
                                            if (!sel.isEmpty) {
                                                ActiveRustSelection(
                                                    pageIndex = pageIdx,
                                                    result = sel,
                                                    handles = handles,
                                                    showActions = !isDragging,
                                                )
                                            } else {
                                                null
                                            }
                                    }
                                },
                                onDrag = { change, _ ->
                                    change.consume()
                                    if (layoutHandle <= 0L) return@detectDragGesturesAfterLongPress
                                    val handleSnapshot = layoutHandle
                                    val isVertSnapshot = layoutIsVertical
                                    val seq = ++dragSeq
                                    val endPos = change.position
                                    scope.launch {
                                        val (sel, handles) =
                                            withContext(Dispatchers.Default) {
                                                val s =
                                                    selectRustRange(
                                                        layoutHandle = handleSnapshot,
                                                        isVertical = isVertSnapshot,
                                                        pageIndex = pageIdx,
                                                        x1 = dragStart.x,
                                                        y1 = dragStart.y,
                                                        x2 = endPos.x,
                                                        y2 = endPos.y,
                                                    )
                                                val h =
                                                    fetchSelectionHandles(
                                                        handleSnapshot,
                                                        isVertSnapshot,
                                                        pageIdx,
                                                        s,
                                                    )
                                                s to h
                                            }
                                        if (seq != dragSeq ||
                                            layoutHandle != handleSnapshot ||
                                            layoutIsVertical != isVertSnapshot
                                        ) {
                                            return@launch
                                        }
                                        if (!sel.isEmpty) {
                                            activeSelection =
                                                ActiveRustSelection(
                                                    pageIndex = pageIdx,
                                                    result = sel,
                                                    handles = handles,
                                                    showActions = !isDragging,
                                                )
                                        }
                                    }
                                },
                                onDragEnd = {
                                    isDragging = false
                                    val current = activeSelection
                                    if (current != null && current.pageIndex == pageIdx && !current.result.isEmpty) {
                                        activeSelection = current.copy(showActions = true)
                                    }
                                },
                                onDragCancel = {
                                    isDragging = false
                                    ++dragSeq
                                    activeSelection = null
                                },
                            )
                        }
                } else {
                    Modifier
                }

            Box(
                modifier =
                    Modifier
                        .fillMaxSize()
                        .readerBackgroundTexture(
                            baseColor = effectivePalette.backgroundColor,
                            texture = settings.backgroundTexture,
                            intensity = settings.sanitizedTextureIntensity,
                            isDark = isDark,
                            customTexture = settings.activeCustomTexture,
                            textureScale = settings.sanitizedTextureScale,
                        ).then(interactiveModifier),
            ) {
                if (effectiveDisplayList != null) {
                    RustDisplayListPage(
                        displayList = effectiveDisplayList,
                        imageBitmaps = pageImageBitmaps,
                        preferredFontFamily = settings.fontFamily,
                        selectedCustomFont = selectedCustomFont,
                        respectPublisherStyles = settings.publisherStyles,
                        publisherColorMode = settings.publisherColorMode,
                        defaultTextArgb = effectivePalette.textColor.toArgb(),
                        isDarkTheme = isDark,
                        modifier = Modifier.fillMaxSize(),
                    )
                    if (interactive && pageDisplayList != null) {
                        RustEmbeddedMediaOverlay(
                            displayList = pageDisplayList,
                            viewportWidthPx = widthPx.toFloat(),
                            viewportHeightPx = heightPx.toFloat(),
                            bookHandle = bookHandle,
                            textColor = effectivePalette.textColor,
                            accentColor = accentColor,
                            surfaceColor = effectivePalette.backgroundColor,
                            modifier = Modifier.fillMaxSize(),
                        )
                    }
                } else if (effectiveBitmap != null && !effectiveBitmap.isRecycled) {
                    Image(
                        bitmap = effectiveBitmap.asImageBitmap(),
                        contentDescription = null,
                        contentScale = ContentScale.FillBounds,
                        modifier = Modifier.fillMaxSize(),
                    )
                } else {
                    Box(modifier = Modifier.fillMaxSize())
                }

                if (pageSelection != null && !pageSelection.result.isEmpty) {
                    val resolvedHandles = resolveSelectionHandles(pageSelection.result, pageSelection.handles)
                    val selTint = accentColor.copy(alpha = if (isDark) 0.34f else 0.24f)
                    val cornerPx = with(density) { 4.dp.toPx() }
                    val stemStrokePx = with(density) { SELECTION_STEM_STROKE_DP.dp.toPx() }
                    Canvas(modifier = Modifier.fillMaxSize()) {
                        for (rect in pageSelection.result.rects) {
                            val w = (rect.right - rect.left).coerceAtLeast(1f)
                            val h = (rect.bottom - rect.top).coerceAtLeast(1f)
                            drawRoundRect(
                                color = selTint,
                                topLeft = Offset(rect.left, rect.top),
                                size = Size(w, h),
                                cornerRadius = CornerRadius(cornerPx, cornerPx),
                            )
                        }
                        if (resolvedHandles != null) {
                            drawLine(
                                color = accentColor,
                                start = Offset(resolvedHandles.startLeft, resolvedHandles.startTop),
                                end = Offset(resolvedHandles.startLeft, resolvedHandles.startBottom),
                                strokeWidth = stemStrokePx,
                            )
                            drawLine(
                                color = accentColor,
                                start = Offset(resolvedHandles.endRight, resolvedHandles.endTop),
                                end = Offset(resolvedHandles.endRight, resolvedHandles.endBottom),
                                strokeWidth = stemStrokePx,
                            )
                        }
                    }

                    if (resolvedHandles != null) {
                        val currentHandlesState by rememberUpdatedState(resolvedHandles)
                        RustSelectionTeardropHandle(
                            isStart = true,
                            tipX = resolvedHandles.startLeft,
                            tipY = resolvedHandles.startBottom,
                            accentColor = accentColor,
                            surfaceColor = effectivePalette.backgroundColor,
                            layoutHandle = layoutHandle,
                            pageIndex = pageIdx,
                            onDragBegin = {
                                isDragging = true
                                val h = currentHandlesState
                                val anchor =
                                    Offset(
                                        (h.endLeft + h.endRight) * 0.5f,
                                        (h.endTop + h.endBottom) * 0.5f,
                                    )
                                val startPoint =
                                    Offset(
                                        (h.startLeft + h.startRight) * 0.5f,
                                        (h.startTop + h.startBottom) * 0.5f,
                                    )
                                val current = activeSelection
                                if (current != null && current.pageIndex == pageIdx) {
                                    activeSelection = current.copy(showActions = false)
                                }
                                anchor to startPoint
                            },
                            onDragMove = { anchor, moving ->
                                val handleSnapshot = layoutHandle
                                val isVertSnapshot = layoutIsVertical
                                if (handleSnapshot <= 0L) return@RustSelectionTeardropHandle
                                val clampedX = moving.x.coerceIn(0f, widthPx.toFloat())
                                val clampedY = moving.y.coerceIn(0f, heightPx.toFloat())
                                val seq = ++dragSeq
                                scope.launch {
                                    val (sel, handles) =
                                        withContext(Dispatchers.Default) {
                                            val s =
                                                selectRustRange(
                                                    layoutHandle = handleSnapshot,
                                                    isVertical = isVertSnapshot,
                                                    pageIndex = pageIdx,
                                                    x1 = anchor.x,
                                                    y1 = anchor.y,
                                                    x2 = clampedX,
                                                    y2 = clampedY,
                                                )
                                            val h =
                                                fetchSelectionHandles(
                                                    handleSnapshot,
                                                    isVertSnapshot,
                                                    pageIdx,
                                                    s,
                                                )
                                            s to h
                                        }
                                    if (seq != dragSeq ||
                                        layoutHandle != handleSnapshot ||
                                        layoutIsVertical != isVertSnapshot
                                    ) {
                                        return@launch
                                    }
                                    if (!sel.isEmpty) {
                                        activeSelection =
                                            ActiveRustSelection(
                                                pageIndex = pageIdx,
                                                result = sel,
                                                handles = handles,
                                                showActions = false,
                                            )
                                    }
                                }
                            },
                            onDragFinished = {
                                isDragging = false
                                val current = activeSelection
                                if (current != null && current.pageIndex == pageIdx && !current.result.isEmpty) {
                                    activeSelection = current.copy(showActions = true)
                                }
                            },
                        )
                        RustSelectionTeardropHandle(
                            isStart = false,
                            tipX = resolvedHandles.endRight,
                            tipY = resolvedHandles.endBottom,
                            accentColor = accentColor,
                            surfaceColor = effectivePalette.backgroundColor,
                            layoutHandle = layoutHandle,
                            pageIndex = pageIdx,
                            onDragBegin = {
                                isDragging = true
                                val h = currentHandlesState
                                val anchor =
                                    Offset(
                                        (h.startLeft + h.startRight) * 0.5f,
                                        (h.startTop + h.startBottom) * 0.5f,
                                    )
                                val startPoint =
                                    Offset(
                                        (h.endLeft + h.endRight) * 0.5f,
                                        (h.endTop + h.endBottom) * 0.5f,
                                    )
                                val current = activeSelection
                                if (current != null && current.pageIndex == pageIdx) {
                                    activeSelection = current.copy(showActions = false)
                                }
                                anchor to startPoint
                            },
                            onDragMove = { anchor, moving ->
                                val handleSnapshot = layoutHandle
                                val isVertSnapshot = layoutIsVertical
                                if (handleSnapshot <= 0L) return@RustSelectionTeardropHandle
                                val clampedX = moving.x.coerceIn(0f, widthPx.toFloat())
                                val clampedY = moving.y.coerceIn(0f, heightPx.toFloat())
                                val seq = ++dragSeq
                                scope.launch {
                                    val (sel, handles) =
                                        withContext(Dispatchers.Default) {
                                            val s =
                                                selectRustRange(
                                                    layoutHandle = handleSnapshot,
                                                    isVertical = isVertSnapshot,
                                                    pageIndex = pageIdx,
                                                    x1 = anchor.x,
                                                    y1 = anchor.y,
                                                    x2 = clampedX,
                                                    y2 = clampedY,
                                                )
                                            val h =
                                                fetchSelectionHandles(
                                                    handleSnapshot,
                                                    isVertSnapshot,
                                                    pageIdx,
                                                    s,
                                                )
                                            s to h
                                        }
                                    if (seq != dragSeq ||
                                        layoutHandle != handleSnapshot ||
                                        layoutIsVertical != isVertSnapshot
                                    ) {
                                        return@launch
                                    }
                                    if (!sel.isEmpty) {
                                        activeSelection =
                                            ActiveRustSelection(
                                                pageIndex = pageIdx,
                                                result = sel,
                                                handles = handles,
                                                showActions = false,
                                            )
                                    }
                                }
                            },
                            onDragFinished = {
                                isDragging = false
                                val current = activeSelection
                                if (current != null && current.pageIndex == pageIdx && !current.result.isEmpty) {
                                    activeSelection = current.copy(showActions = true)
                                }
                            },
                        )
                    }

                    if (pageSelection.showActions) {
                        RustSelectionActionPill(
                            selection = pageSelection.result,
                            viewportWidthPx = widthPx,
                            viewportHeightPx = heightPx,
                            isDark = isDark,
                            surfaceColor = effectivePalette.backgroundColor,
                            inkColor = effectivePalette.textColor,
                            accentColor = accentColor,
                            onCopy = {
                                currentOnCopySelection(pageSelection.result.text)
                                activeSelection = null
                            },
                            onDefine = {
                                currentOnDefineSelection(pageSelection.result.text)
                                activeSelection = null
                            },
                            onHighlight = {
                                val r = pageSelection.result
                                currentOnHighlightSelection(r.startBlock, r.startChar, r.endChar, r.text)
                                activeSelection = null
                            },
                            onNote = {
                                val r = pageSelection.result
                                currentOnNoteSelection(r.startBlock, r.startChar, r.endChar, r.text)
                                activeSelection = null
                            },
                            onDismiss = {
                                activeSelection = null
                            },
                        )
                    }
                }
            }
        }

        if (layoutFailed || !RustRenderBridge.isAvailable) {
            Box(
                modifier = Modifier.fillMaxSize(),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text =
                        if (!RustRenderBridge.isAvailable) {
                            stringResource(UiR.string.rust_renderer_unavailable)
                        } else {
                            stringResource(UiR.string.rust_renderer_layout_failed)
                        },
                    style = MaterialTheme.typography.bodyMedium,
                    color = effectivePalette.textColor.copy(alpha = 0.7f),
                )
            }
        } else if (settings.readingMode == ReadingMode.CONTINUOUS_VERTICAL && !verticalMode) {
            RustContinuousView(
                layoutHandle = layoutHandle,
                layoutChapterIndex = layoutChapterIndex,
                chapterIndex = chapterIndex,
                chapterCount = chapterCount,
                pageCount = pageCount,
                initialPageIndex = initialPageIndex,
                pageHeightDp = pageHeightDp,
                chapterSwipeThresholdPx = chapterSwipeThresholdPx,
                navigator = navigator,
                onActivePageChanged = { activePageIndex = it },
                onLayoutSynced = { syncedLayoutHandle = it },
                onChapterStep = { delta, targetPage -> currentOnChapterStep(delta, targetPage) },
                onPageTurnActiveChanged = onPageTurnActiveChanged,
                pageContent = renderRustPage,
                modifier = Modifier.fillMaxSize(),
            )
        } else {
            RustPagedStage(
                layoutHandle = layoutHandle,
                layoutChapterIndex = layoutChapterIndex,
                chapterIndex = chapterIndex,
                chapterCount = chapterCount,
                pageCount = pageCount,
                initialPageIndex = initialPageIndex,
                reverseLayout = effectiveReverseLayout,
                settings = settings,
                backgroundColor = effectivePalette.backgroundColor,
                isDark = isDark,
                captureSignature = captureSignature,
                chapterSwipeThresholdPx = chapterSwipeThresholdPx,
                navigator = navigator,
                onActivePageChanged = { activePageIndex = it },
                onLayoutSynced = { syncedLayoutHandle = it },
                onChapterStep = { delta, targetPage -> currentOnChapterStep(delta, targetPage) },
                onPageTurnActiveChanged = onPageTurnActiveChanged,
                pageContent = renderRustPage,
                modifier = Modifier.fillMaxSize(),
            )
        }

        if (guideLineYPx != null &&
            guideLineYPx.isFinite() &&
            guideLineYPx >= 0f &&
            guideLineYPx <= heightPx.toFloat()
        ) {
            val guideStrokePx = with(density) { 1.5.dp.toPx() }
            val guideColor = accentColor.copy(alpha = if (isDark) 0.42f else 0.34f)
            Canvas(modifier = Modifier.fillMaxSize()) {
                drawLine(
                    color = guideColor,
                    start = Offset(0f, guideLineYPx),
                    end = Offset(size.width, guideLineYPx),
                    strokeWidth = guideStrokePx,
                )
            }
        }

        inlinePinchSession?.let { session ->
            RustInlinePinchOverlay(
                session = session,
                containerSize = IntSize(widthPx, heightPx),
                onExpandToViewer = { img ->
                    inlinePinchSession = null
                    zoomedImage = img
                },
                onClearSession = { key ->
                    if (inlinePinchSession?.key == key) {
                        inlinePinchSession = null
                    }
                },
            )
        }

        zoomedImage?.let { img ->
            RustImageZoomDialog(
                image = img,
                bookHandle = bookHandle,
                onDismiss = { zoomedImage = null },
            )
        }
    }
}

@Composable
private fun RustSelectionTeardropHandle(
    isStart: Boolean,
    tipX: Float,
    tipY: Float,
    accentColor: Color,
    surfaceColor: Color,
    layoutHandle: Long,
    pageIndex: Int,
    onDragBegin: () -> Pair<Offset, Offset>,
    onDragMove: (anchor: Offset, moving: Offset) -> Unit,
    onDragFinished: () -> Unit,
) {
    val density = LocalDensity.current
    val touchPx = with(density) { SELECTION_HANDLE_TOUCH_DP.dp.toPx() }
    val tipTopPx = with(density) { SELECTION_HANDLE_TIP_TOP_DP.dp.toPx() }
    val tipEdgePx = with(density) { SELECTION_HANDLE_TIP_EDGE_DP.dp.toPx() }

    val currentOnDragBegin by rememberUpdatedState(onDragBegin)
    val currentOnDragMove by rememberUpdatedState(onDragMove)
    val currentOnDragFinished by rememberUpdatedState(onDragFinished)

    val shape =
        if (isStart) {
            RoundedCornerShape(
                topStartPercent = 50,
                topEndPercent = 0,
                bottomEndPercent = 50,
                bottomStartPercent = 50,
            )
        } else {
            RoundedCornerShape(
                topStartPercent = 0,
                topEndPercent = 50,
                bottomEndPercent = 50,
                bottomStartPercent = 50,
            )
        }

    val offsetX =
        if (isStart) {
            (tipX - (touchPx - tipEdgePx)).roundToInt()
        } else {
            (tipX - tipEdgePx).roundToInt()
        }
    val offsetY = (tipY - tipTopPx).roundToInt()

    val handleDesc =
        stringResource(
            if (isStart) UiR.string.rust_selection_start_handle else UiR.string.rust_selection_end_handle,
        )
    Box(
        modifier =
            Modifier
                .offset { IntOffset(offsetX, offsetY) }
                .size(SELECTION_HANDLE_TOUCH_DP.dp)
                .semantics {
                    contentDescription = handleDesc
                }.pointerInput(layoutHandle, pageIndex, isStart) {
                    var anchor = Offset.Zero
                    var moving = Offset.Zero
                    detectDragGestures(
                        onDragStart = {
                            val pair = currentOnDragBegin()
                            anchor = pair.first
                            moving = pair.second
                        },
                        onDrag = { change, dragAmount ->
                            change.consume()
                            moving += dragAmount
                            currentOnDragMove(anchor, moving)
                        },
                        onDragEnd = { currentOnDragFinished() },
                        onDragCancel = { currentOnDragFinished() },
                    )
                },
    ) {
        Box(
            modifier =
                Modifier
                    .align(if (isStart) Alignment.TopEnd else Alignment.TopStart)
                    .padding(
                        top = SELECTION_HANDLE_TIP_TOP_DP.dp,
                        start = if (isStart) 0.dp else SELECTION_HANDLE_TIP_EDGE_DP.dp,
                        end = if (isStart) SELECTION_HANDLE_TIP_EDGE_DP.dp else 0.dp,
                    ).size(SELECTION_HANDLE_DROP_DP.dp)
                    .shadow(elevation = 3.dp, shape = shape, clip = false)
                    .background(color = accentColor, shape = shape)
                    .border(width = 1.dp, color = surfaceColor.copy(alpha = 0.85f), shape = shape)
                    .clip(shape),
        )
    }
}

@Composable
private fun RustSelectionActionPill(
    selection: RustSelectionResult,
    viewportWidthPx: Int,
    viewportHeightPx: Int,
    isDark: Boolean,
    surfaceColor: Color,
    inkColor: Color,
    accentColor: Color,
    onCopy: () -> Unit,
    onDefine: () -> Unit,
    onHighlight: () -> Unit,
    onNote: () -> Unit,
    onDismiss: () -> Unit,
) {
    val density = LocalDensity.current
    val glassEnabled = LocalQuietGlassEnabled.current
    val pillShape = RoundedCornerShape(999.dp)
    val pillHeightPx = with(density) { SELECTION_PILL_HEIGHT_DP.dp.toPx() }
    val pillWidthEstPx = with(density) { SELECTION_PILL_EST_WIDTH_DP.dp.toPx() }
    val marginPx = with(density) { SELECTION_PILL_MARGIN_DP.dp.toPx() }
    val handleClearancePx = with(density) { (SELECTION_HANDLE_DROP_DP + 6f).dp.toPx() }

    val minLeft = selection.rects.minOf { it.left }
    val maxRight = selection.rects.maxOf { it.right }
    val minTop = selection.rects.minOf { it.top }
    val maxBottom = selection.rects.maxOf { it.bottom }

    val centerX = (minLeft + maxRight) * 0.5f
    val rawOffsetX = centerX - pillWidthEstPx * 0.5f
    val maxOffsetX = max(marginPx, viewportWidthPx - pillWidthEstPx - marginPx)
    val offsetX = rawOffsetX.coerceIn(marginPx, maxOffsetX).roundToInt()

    val aboveY = minTop - pillHeightPx - marginPx
    val belowY = maxBottom + handleClearancePx
    val offsetY =
        if (aboveY >= marginPx) {
            aboveY
        } else {
            min(belowY, max(marginPx, viewportHeightPx - pillHeightPx - marginPx))
        }.roundToInt()

    val borderColor = inkColor.copy(alpha = if (isDark) 0.22f else 0.14f)
    val pillBg =
        if (isDark) {
            Color(
                red = (surfaceColor.red + 0.08f).coerceAtMost(1f),
                green = (surfaceColor.green + 0.08f).coerceAtMost(1f),
                blue = (surfaceColor.blue + 0.08f).coerceAtMost(1f),
                alpha = 0.94f,
            )
        } else {
            Color(
                red = (surfaceColor.red + 0.04f).coerceAtMost(1f),
                green = (surfaceColor.green + 0.04f).coerceAtMost(1f),
                blue = (surfaceColor.blue + 0.04f).coerceAtMost(1f),
                alpha = 0.96f,
            )
        }

    Row(
        modifier =
            Modifier
                .offset { IntOffset(offsetX, offsetY) }
                .quietGlassBackground(
                    color = pillBg,
                    isDark = isDark,
                    shape = pillShape,
                    enabled = glassEnabled,
                    border = BorderStroke(0.75.dp, borderColor),
                    shadowElevation = 8.dp,
                ).padding(horizontal = 6.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        SelectionPillButton(
            icon = Lucide.Copy,
            label = stringResource(UiR.string.action_copy),
            tint = inkColor,
            onClick = onCopy,
        )
        SelectionPillButton(
            icon = Lucide.BookOpen,
            label = stringResource(UiR.string.rust_selection_define),
            tint = inkColor,
            onClick = onDefine,
        )
        SelectionPillButton(
            icon = Lucide.Highlighter,
            label = stringResource(UiR.string.rust_selection_highlight),
            tint = accentColor,
            onClick = onHighlight,
        )
        SelectionPillButton(
            icon = Lucide.Pencil,
            label = stringResource(UiR.string.rust_selection_note),
            tint = inkColor,
            onClick = onNote,
        )
        Box(
            modifier =
                Modifier
                    .size(30.dp)
                    .clip(pillShape)
                    .clickable(onClick = onDismiss),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = Lucide.X,
                contentDescription = stringResource(UiR.string.rust_selection_clear),
                tint = inkColor.copy(alpha = 0.65f),
                modifier = Modifier.size(15.dp),
            )
        }
    }
}

private fun disposeRustLayout(
    layoutHandle: Long,
    isVertical: Boolean,
) {
    if (isVertical) {
        RustRenderBridge.disposeVerticalLayout(layoutHandle)
    } else {
        RustRenderBridge.disposeLayout(layoutHandle)
    }
}

private fun selectRustRange(
    layoutHandle: Long,
    isVertical: Boolean,
    pageIndex: Int,
    x1: Float,
    y1: Float,
    x2: Float,
    y2: Float,
): RustSelectionResult =
    if (isVertical) {
        RustRenderBridge.selectRangeVertical(
            layoutHandle = layoutHandle,
            pageIndex = pageIndex,
            x1 = x1,
            y1 = y1,
            x2 = x2,
            y2 = y2,
        )
    } else {
        RustRenderBridge.selectRange(
            layoutHandle = layoutHandle,
            pageIndex = pageIndex,
            x1 = x1,
            y1 = y1,
            x2 = x2,
            y2 = y2,
        )
    }

private fun fetchSelectionHandles(
    layoutHandle: Long,
    isVertical: Boolean,
    pageIndex: Int,
    selection: RustSelectionResult,
): RustSelectionHandles? {
    if (selection.isEmpty || isVertical) return null
    return RustRenderBridge.getSelectionHandleRects(
        layoutHandle = layoutHandle,
        pageIndex = pageIndex,
        startBlock = selection.startBlock,
        startChar = selection.startChar,
        endBlock = selection.endBlock,
        endChar = selection.endChar,
    )
}

private fun resolveSelectionHandles(
    selection: RustSelectionResult,
    exact: RustSelectionHandles?,
): RustSelectionHandles? {
    if (exact != null) return exact
    val first = selection.rects.firstOrNull() ?: return null
    val last = selection.rects.lastOrNull() ?: return null
    return RustSelectionHandles(
        startLeft = first.left,
        startTop = first.top,
        startRight = first.right,
        startBottom = first.bottom,
        endLeft = last.left,
        endTop = last.top,
        endRight = last.right,
        endBottom = last.bottom,
    )
}

@Composable
private fun SelectionPillButton(
    icon: ImageVector,
    label: String,
    tint: Color,
    onClick: () -> Unit,
) {
    Row(
        modifier =
            Modifier
                .clip(RoundedCornerShape(999.dp))
                .clickable(onClick = onClick)
                .padding(horizontal = 9.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(5.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = label,
            tint = tint,
            modifier = Modifier.size(15.dp),
        )
        Text(
            text = label,
            color = tint,
            fontSize = 12.sp,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
        )
    }
}

private fun rgbaToBitmap(
    rgba: ByteArray?,
    widthPx: Int,
    heightPx: Int,
): Bitmap? {
    if (rgba == null || widthPx <= 0 || heightPx <= 0) return null
    val expected = widthPx.toLong() * heightPx.toLong() * 4L
    if (rgba.size.toLong() != expected) return null
    return runCatching {
        val bitmap = Bitmap.createBitmap(widthPx, heightPx, Bitmap.Config.ARGB_8888)
        bitmap.copyPixelsFromBuffer(ByteBuffer.wrap(rgba))
        bitmap
    }.getOrNull()
}
