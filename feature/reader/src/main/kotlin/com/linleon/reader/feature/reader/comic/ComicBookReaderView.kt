package com.linleon.reader.feature.reader.comic

import android.graphics.BitmapFactory
import android.util.LruCache
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsIgnoringVisibility
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.composables.icons.lucide.ArrowUpDown
import com.composables.icons.lucide.Lucide
import com.linleon.reader.core.ui.components.ErrorStateView
import com.linleon.reader.core.ui.components.LocalQuietGlassEnabled
import com.linleon.reader.core.ui.components.SmartFitImage
import com.linleon.reader.core.ui.components.quietGlassBackground
import com.linleon.reader.core.ui.theme.LocalReaderIsDark
import com.linleon.reader.model.BookCoverFitMode
import com.linleon.reader.model.BookFormat
import com.linleon.reader.model.ComicArchiveExtractor
import com.linleon.reader.model.LocatorData
import com.linleon.reader.model.ReaderAction
import com.linleon.reader.model.ReaderGestureConfig
import com.linleon.reader.model.ReaderSettings
import com.linleon.reader.model.ReadingMode
import com.linleon.reader.model.TapGridCell
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.roundToInt
import com.linleon.reader.core.ui.R as UiR

private const val PAGE_HREF_PREFIX = "page:"
private const val DOUBLE_TAP_ZOOM_SCALE = 2.2f
private const val MAX_ZOOM_SCALE = 4.0f
private const val ZOOM_ACTIVE_THRESHOLD = 1.02f
private const val BYTES_PER_PIXEL = 4L
private const val KB_BYTES = 1024L
private const val HEAP_CACHE_DIVISOR = 8L
private const val MIN_CACHE_KB = 16 * 1024
private const val MAX_CACHE_KB = 64 * 1024
private const val HORIZONTAL_MAX_WIDTH_PX = 2048
private const val HORIZONTAL_MAX_HEIGHT_PX = 2400
private const val VERTICAL_MAX_WIDTH_PX = 1600
private const val VERTICAL_MAX_HEIGHT_PX = 4096
private const val MAX_DECODED_PIXELS = 4_200_000L
private const val WEBTOON_PLACEHOLDER_HEIGHT_DP = 420
private const val MIN_TOUCH_COUNT_PINCH = 2
private const val PAGE_COUNTER_ALPHA = 0.62f
private const val TOGGLE_PILL_ALPHA = 0.88f

/** Controller allowing parent overlay controls, bookmarks, scrubber, and volume keys to navigate CBZ comics. */
class ComicReaderNavigatorController {
    internal var stepPage: ((Int) -> Unit)? = null
    internal var jumpToPage: ((Int) -> Unit)? = null
    internal var jumpToProgression: ((Double) -> Unit)? = null

    fun goForward() {
        stepPage?.invoke(1)
    }

    fun goBackward() {
        stepPage?.invoke(-1)
    }

    fun goToPage(pageIndex: Int) {
        jumpToPage?.invoke(pageIndex)
    }

    fun goToProgression(progression: Double) {
        jumpToProgression?.invoke(progression.coerceIn(0.0, 1.0))
    }
}

/** Pill toggle switching CBZ horizontal paging between LTR comic order and RTL manga order. */
@Composable
fun ComicDirectionTogglePill(
    isRtl: Boolean,
    onToggle: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val toggleCd = stringResource(UiR.string.comic_direction_toggle_cd)
    val label = stringResource(if (isRtl) UiR.string.comic_direction_rtl else UiR.string.comic_direction_ltr)
    val glassEnabled = LocalQuietGlassEnabled.current
    val isDark = LocalReaderIsDark.current
    Box(
        modifier =
            modifier
                .quietGlassBackground(
                    color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = TOGGLE_PILL_ALPHA),
                    isDark = isDark,
                    shape = RoundedCornerShape(999.dp),
                    enabled = glassEnabled,
                    shadowElevation = 4.dp,
                ).semantics { contentDescription = toggleCd }
                .clickable(onClick = onToggle),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                imageVector = Lucide.ArrowUpDown,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.size(15.dp),
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface,
            )
        }
    }
}

/** Full-bleed pure-Kotlin CBZ comic viewer supporting paginated horizontal (LTR/RTL) and vertical webtoon modes. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ComicBookReaderView(
    archiveFile: File?,
    pages: List<String>,
    loadFailed: Boolean,
    format: BookFormat,
    settings: ReaderSettings,
    initialLocator: LocatorData?,
    controller: ComicReaderNavigatorController,
    isRtl: Boolean,
    onLocatorChanged: (LocatorData) -> Unit,
    onToggleOverlay: () -> Unit,
    onReaderAction: (ReaderAction) -> Unit,
    onBack: () -> Unit,
    backgroundColor: Color = Color.Black,
    showFooterCounter: Boolean = false,
    modifier: Modifier = Modifier,
) {
    if (loadFailed || archiveFile == null) {
        ErrorStateView(
            message = stringResource(UiR.string.comic_corrupted_archive),
            retryLabel = stringResource(UiR.string.reader_back_to_library),
            onRetry = onBack,
            modifier = modifier.background(backgroundColor),
        )
        return
    }
    if (pages.isEmpty()) {
        ErrorStateView(
            message = stringResource(UiR.string.comic_empty_archive),
            retryLabel = stringResource(UiR.string.reader_back_to_library),
            onRetry = onBack,
            modifier = modifier.background(backgroundColor),
        )
        return
    }

    val archiveKey = archiveFile.absolutePath
    val bitmapCache = remember(archiveKey) { createPageBitmapCache() }
    DisposableEffect(bitmapCache) {
        onDispose { bitmapCache.evictAll() }
    }

    val initialPageIndex =
        remember(archiveKey, pages.size) {
            resolveInitialPageIndex(initialLocator, pages.size)
        }
    var currentPageIndex by remember(archiveKey) { mutableIntStateOf(initialPageIndex) }
    var lastReportedPage by remember(archiveKey) { mutableIntStateOf(-1) }
    val latestOnLocatorChanged by rememberUpdatedState(onLocatorChanged)
    val latestGestureConfig by rememberUpdatedState(settings.effectiveGestureConfig(settings.comicReadingMode))
    val latestIsRtl by rememberUpdatedState(isRtl)
    val isVertical = settings.comicReadingMode == ReadingMode.CONTINUOUS_VERTICAL

    fun emitPageLocator(index: Int) {
        val clamped = index.coerceIn(0, pages.lastIndex)
        currentPageIndex = clamped
        if (clamped == lastReportedPage) return
        lastReportedPage = clamped
        val progression = computePageProgression(clamped, pages.size)
        latestOnLocatorChanged(
            LocatorData(
                href = "$PAGE_HREF_PREFIX$clamped",
                type = format.mimeType,
                progression = progression,
                totalProgression = progression,
                position = clamped + 1,
            ),
        )
    }

    fun handleTap(
        normalizedX: Float,
        normalizedY: Float,
    ) {
        val config = latestGestureConfig
        val mirrorRtl = !isVertical && latestIsRtl && config.mirrorInRtl
        val action = resolveComicTapAction(normalizedX, normalizedY, config, mirrorRtl)
        when (action) {
            ReaderAction.TOGGLE_MENU -> onToggleOverlay()
            else -> onReaderAction(action)
        }
    }

    Box(
        modifier =
            modifier
                .fillMaxSize()
                .background(backgroundColor),
    ) {
        if (isVertical) {
            ComicVerticalWebtoonPager(
                archiveFile = archiveFile,
                archiveKey = archiveKey,
                pages = pages,
                initialPageIndex = currentPageIndex,
                cache = bitmapCache,
                controller = controller,
                animateScroll = settings.animatePageTurns,
                onVisiblePageChanged = ::emitPageLocator,
                onTap = ::handleTap,
            )
        } else {
            ComicHorizontalPager(
                archiveFile = archiveFile,
                archiveKey = archiveKey,
                pages = pages,
                initialPageIndex = currentPageIndex,
                isRtl = isRtl,
                cache = bitmapCache,
                controller = controller,
                animateScroll = settings.animatePageTurns,
                onVisiblePageChanged = ::emitPageLocator,
                onTap = ::handleTap,
            )
        }

        if (showFooterCounter) {
            Surface(
                modifier =
                    Modifier
                        .align(Alignment.BottomEnd)
                        .windowInsetsPadding(WindowInsets.navigationBarsIgnoringVisibility)
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                shape = RoundedCornerShape(999.dp),
                color = Color.Black.copy(alpha = PAGE_COUNTER_ALPHA),
            ) {
                Text(
                    text = stringResource(UiR.string.comic_page_counter, currentPageIndex + 1, pages.size),
                    style = MaterialTheme.typography.labelSmall,
                    color = Color.White,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                )
            }
        }
    }
}

@Composable
private fun ComicHorizontalPager(
    archiveFile: File,
    archiveKey: String,
    pages: List<String>,
    initialPageIndex: Int,
    isRtl: Boolean,
    cache: LruCache<String, ImageBitmap>,
    controller: ComicReaderNavigatorController,
    animateScroll: Boolean,
    onVisiblePageChanged: (Int) -> Unit,
    onTap: (Float, Float) -> Unit,
) {
    val pagerState =
        rememberPagerState(
            initialPage = initialPageIndex.coerceIn(0, pages.lastIndex),
            pageCount = { pages.size },
        )
    val scope = rememberCoroutineScope()
    var activePageZoomed by remember(archiveKey) { mutableStateOf(false) }

    LaunchedEffect(pagerState, pages.size) {
        snapshotFlow { pagerState.currentPage }
            .distinctUntilChanged()
            .collect { pageIdx ->
                activePageZoomed = false
                onVisiblePageChanged(pageIdx)
            }
    }

    DisposableEffect(controller, pagerState, pages.size, animateScroll) {
        fun scrollTo(targetIndex: Int) {
            val clamped = targetIndex.coerceIn(0, pages.lastIndex)
            scope.launch {
                if (animateScroll) {
                    pagerState.animateScrollToPage(clamped)
                } else {
                    pagerState.scrollToPage(clamped)
                }
            }
        }
        controller.stepPage = { delta -> scrollTo(pagerState.currentPage + delta) }
        controller.jumpToPage = ::scrollTo
        controller.jumpToProgression = { progression ->
            scrollTo((progression * pages.lastIndex).roundToInt())
        }
        onDispose {
            controller.stepPage = null
            controller.jumpToPage = null
            controller.jumpToProgression = null
        }
    }

    HorizontalPager(
        state = pagerState,
        key = { pages[it] },
        reverseLayout = isRtl,
        userScrollEnabled = !activePageZoomed,
        beyondViewportPageCount = 1,
        modifier = Modifier.fillMaxSize(),
    ) { pageIndex ->
        val isCurrentPage = pagerState.currentPage == pageIndex
        ComicPageSurface(
            archiveFile = archiveFile,
            archiveKey = archiveKey,
            entryName = pages[pageIndex],
            pageIndex = pageIndex,
            totalPages = pages.size,
            isVertical = false,
            isCurrentPage = isCurrentPage,
            cache = cache,
            onZoomChanged = { zoomed ->
                if (isCurrentPage) {
                    activePageZoomed = zoomed
                }
            },
            onTap = onTap,
            modifier = Modifier.fillMaxSize(),
        )
    }
}

@Composable
private fun ComicVerticalWebtoonPager(
    archiveFile: File,
    archiveKey: String,
    pages: List<String>,
    initialPageIndex: Int,
    cache: LruCache<String, ImageBitmap>,
    controller: ComicReaderNavigatorController,
    animateScroll: Boolean,
    onVisiblePageChanged: (Int) -> Unit,
    onTap: (Float, Float) -> Unit,
) {
    val listState =
        rememberLazyListState(
            initialFirstVisibleItemIndex = initialPageIndex.coerceIn(0, pages.lastIndex),
        )
    val scope = rememberCoroutineScope()
    var zoomedPages by remember(archiveKey) { mutableStateOf(emptySet<Int>()) }

    LaunchedEffect(listState, pages.size) {
        snapshotFlow { listState.firstVisibleItemIndex }
            .distinctUntilChanged()
            .collect { pageIdx ->
                onVisiblePageChanged(pageIdx)
            }
    }

    DisposableEffect(controller, listState, pages.size, animateScroll) {
        fun scrollTo(targetIndex: Int) {
            val clamped = targetIndex.coerceIn(0, pages.lastIndex)
            scope.launch {
                if (animateScroll) {
                    listState.animateScrollToItem(clamped)
                } else {
                    listState.scrollToItem(clamped)
                }
            }
        }
        controller.stepPage = { delta -> scrollTo(listState.firstVisibleItemIndex + delta) }
        controller.jumpToPage = ::scrollTo
        controller.jumpToProgression = { progression ->
            scrollTo((progression * pages.lastIndex).roundToInt())
        }
        onDispose {
            controller.stepPage = null
            controller.jumpToPage = null
            controller.jumpToProgression = null
        }
    }

    LazyColumn(
        state = listState,
        userScrollEnabled = zoomedPages.isEmpty(),
        modifier = Modifier.fillMaxSize(),
    ) {
        itemsIndexed(
            items = pages,
            key = { _, entryName -> entryName },
        ) { pageIndex, entryName ->
            ComicPageSurface(
                archiveFile = archiveFile,
                archiveKey = archiveKey,
                entryName = entryName,
                pageIndex = pageIndex,
                totalPages = pages.size,
                isVertical = true,
                isCurrentPage = true,
                cache = cache,
                onZoomChanged = { zoomed ->
                    zoomedPages =
                        if (zoomed) {
                            zoomedPages + pageIndex
                        } else {
                            zoomedPages - pageIndex
                        }
                },
                onTap = onTap,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

@Composable
private fun ComicPageSurface(
    archiveFile: File,
    archiveKey: String,
    entryName: String,
    pageIndex: Int,
    totalPages: Int,
    isVertical: Boolean,
    isCurrentPage: Boolean,
    cache: LruCache<String, ImageBitmap>,
    onZoomChanged: (Boolean) -> Unit,
    onTap: (Float, Float) -> Unit,
    modifier: Modifier = Modifier,
) {
    val cacheKey =
        remember(archiveKey, entryName, isVertical) {
            "$archiveKey|$entryName|${if (isVertical) "v" else "h"}"
        }
    var bitmap by remember(cacheKey) { mutableStateOf(cache.get(cacheKey)) }
    var decodeFailed by remember(cacheKey) { mutableStateOf(false) }

    LaunchedEffect(cacheKey) {
        if (bitmap != null) return@LaunchedEffect
        val decoded =
            withContext(Dispatchers.IO) {
                decodeComicPageBitmap(archiveFile, entryName, isVertical)
            }
        if (decoded != null) {
            cache.put(cacheKey, decoded)
            bitmap = decoded
        } else {
            decodeFailed = true
        }
    }

    var scale by remember(cacheKey) { mutableFloatStateOf(1f) }
    var offset by remember(cacheKey) { mutableStateOf(Offset.Zero) }
    var containerSize by remember { mutableStateOf(IntSize.Zero) }
    val isZoomed = scale > ZOOM_ACTIVE_THRESHOLD
    val latestOnZoomChanged by rememberUpdatedState(onZoomChanged)
    val latestOnTap by rememberUpdatedState(onTap)
    val latestContainerSize by rememberUpdatedState(containerSize)

    LaunchedEffect(isZoomed) {
        latestOnZoomChanged(isZoomed)
    }
    LaunchedEffect(isCurrentPage) {
        if (!isCurrentPage && isZoomed) {
            scale = 1f
            offset = Offset.Zero
        }
    }
    DisposableEffect(cacheKey) {
        onDispose { latestOnZoomChanged(false) }
    }

    val zoomModifier =
        Modifier.pointerInput(cacheKey) {
            awaitEachGesture {
                awaitFirstDown(requireUnconsumed = false)
                do {
                    val event = awaitPointerEvent()
                    val pressedCount = event.changes.count { it.pressed }
                    val currentlyZoomed = scale > ZOOM_ACTIVE_THRESHOLD
                    if (pressedCount >= MIN_TOUCH_COUNT_PINCH || currentlyZoomed) {
                        val zoomChange = event.calculateZoom()
                        val panChange = event.calculatePan()
                        if (zoomChange != 1f || (currentlyZoomed && panChange != Offset.Zero)) {
                            val nextScale = (scale * zoomChange).coerceIn(1f, MAX_ZOOM_SCALE)
                            scale = nextScale
                            offset =
                                if (nextScale > ZOOM_ACTIVE_THRESHOLD) {
                                    clampZoomOffset(offset + panChange, nextScale, latestContainerSize)
                                } else {
                                    Offset.Zero
                                }
                            event.changes.forEach { change ->
                                if (change.positionChanged()) change.consume()
                            }
                        }
                    }
                } while (event.changes.any { it.pressed })
            }
        }

    val tapModifier =
        Modifier.pointerInput(cacheKey) {
            detectTapGestures(
                onDoubleTap = { tapOffset ->
                    val size = latestContainerSize
                    if (scale > ZOOM_ACTIVE_THRESHOLD) {
                        scale = 1f
                        offset = Offset.Zero
                    } else {
                        val center = Offset(size.width / 2f, size.height / 2f)
                        val focalOffset = (center - tapOffset) * (DOUBLE_TAP_ZOOM_SCALE - 1f)
                        scale = DOUBLE_TAP_ZOOM_SCALE
                        offset = clampZoomOffset(focalOffset, DOUBLE_TAP_ZOOM_SCALE, size)
                    }
                },
                onTap = { tapOffset ->
                    val size = latestContainerSize
                    val width = size.width.coerceAtLeast(1).toFloat()
                    val height = size.height.coerceAtLeast(1).toFloat()
                    latestOnTap(tapOffset.x / width, tapOffset.y / height)
                },
            )
        }

    val pageCd = stringResource(UiR.string.comic_page_cd, pageIndex + 1, totalPages)
    val loaded = bitmap
    Box(
        modifier =
            modifier
                .clipToBounds()
                .onSizeChanged { containerSize = it }
                .then(zoomModifier)
                .then(tapModifier),
        contentAlignment = Alignment.Center,
    ) {
        when {
            loaded != null -> {
                if (isVertical) {
                    Image(
                        bitmap = loaded,
                        contentDescription = pageCd,
                        contentScale = ContentScale.FillWidth,
                        modifier =
                            Modifier
                                .fillMaxWidth()
                                .graphicsLayer {
                                    scaleX = scale
                                    scaleY = scale
                                    translationX = offset.x
                                    translationY = offset.y
                                },
                    )
                } else {
                    SmartFitImage(
                        bitmap = loaded,
                        contentDescription = pageCd,
                        fitMode = BookCoverFitMode.AUTO,
                        fallbackBackgroundColor = Color.Transparent,
                        maxAutoCropFraction = 0f,
                        blurFallbackOnBusyEdges = false,
                        edgeCacheKey = cacheKey,
                        imageModifier =
                            Modifier.graphicsLayer {
                                scaleX = scale
                                scaleY = scale
                                translationX = offset.x
                                translationY = offset.y
                            },
                        modifier = Modifier.fillMaxSize(),
                    )
                }
            }
            decodeFailed -> {
                Box(
                    modifier =
                        if (isVertical) {
                            Modifier.fillMaxWidth().height(WEBTOON_PLACEHOLDER_HEIGHT_DP.dp).padding(24.dp)
                        } else {
                            Modifier.fillMaxSize().padding(24.dp)
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = stringResource(UiR.string.comic_page_decode_error, pageIndex + 1),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                    )
                }
            }
            else -> {
                Box(
                    modifier =
                        if (isVertical) {
                            Modifier.fillMaxWidth().height(WEBTOON_PLACEHOLDER_HEIGHT_DP.dp)
                        } else {
                            Modifier.fillMaxSize()
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    CircularProgressIndicator(modifier = Modifier.size(28.dp), strokeWidth = 2.5.dp)
                }
            }
        }
    }
}

private fun createPageBitmapCache(): LruCache<String, ImageBitmap> {
    val maxKb =
        (Runtime.getRuntime().maxMemory() / KB_BYTES / HEAP_CACHE_DIVISOR)
            .toInt()
            .coerceIn(MIN_CACHE_KB, MAX_CACHE_KB)
    return object : LruCache<String, ImageBitmap>(maxKb) {
        override fun sizeOf(
            key: String,
            value: ImageBitmap,
        ): Int {
            val bytes = value.width.toLong() * value.height.toLong() * BYTES_PER_PIXEL
            return (bytes / KB_BYTES).toInt().coerceAtLeast(1)
        }
    }
}

private fun decodeComicPageBitmap(
    archiveFile: File,
    entryName: String,
    isVertical: Boolean,
): ImageBitmap? {
    val bytes = ComicArchiveExtractor.readPageBytes(archiveFile, entryName).getOrNull() ?: return null
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
    if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
    val maxWidth = if (isVertical) VERTICAL_MAX_WIDTH_PX else HORIZONTAL_MAX_WIDTH_PX
    val maxHeight = if (isVertical) VERTICAL_MAX_HEIGHT_PX else HORIZONTAL_MAX_HEIGHT_PX
    val sampleSize =
        calculateInSampleSize(
            width = bounds.outWidth,
            height = bounds.outHeight,
            maxWidthPx = maxWidth,
            maxHeightPx = maxHeight,
            maxPixels = MAX_DECODED_PIXELS,
        )
    val options = BitmapFactory.Options().apply { inSampleSize = sampleSize }
    return try {
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)?.asImageBitmap()
    } catch (_: OutOfMemoryError) {
        null
    }
}

private fun calculateInSampleSize(
    width: Int,
    height: Int,
    maxWidthPx: Int,
    maxHeightPx: Int,
    maxPixels: Long,
): Int {
    var sampleSize = 1
    while (
        width / sampleSize > maxWidthPx ||
        height / sampleSize > maxHeightPx ||
        (width.toLong() / sampleSize) * (height.toLong() / sampleSize) > maxPixels
    ) {
        sampleSize *= 2
    }
    return sampleSize
}

private fun clampZoomOffset(
    rawOffset: Offset,
    scale: Float,
    containerSize: IntSize,
): Offset {
    val maxX = ((containerSize.width * (scale - 1f)) / 2f).coerceAtLeast(0f)
    val maxY = ((containerSize.height * (scale - 1f)) / 2f).coerceAtLeast(0f)
    return Offset(
        x = rawOffset.x.coerceIn(-maxX, maxX),
        y = rawOffset.y.coerceIn(-maxY, maxY),
    )
}

private fun resolveInitialPageIndex(
    locator: LocatorData?,
    pageCount: Int,
): Int {
    if (pageCount <= 0) return 0
    val byHref =
        locator
            ?.href
            ?.takeIf { it.startsWith(PAGE_HREF_PREFIX) }
            ?.removePrefix(PAGE_HREF_PREFIX)
            ?.toIntOrNull()
    if (byHref != null) return byHref.coerceIn(0, pageCount - 1)
    val progression = locator?.totalProgression ?: locator?.progression ?: 0.0
    if (pageCount > 1 && progression > 0.0) {
        return (progression * (pageCount - 1)).roundToInt().coerceIn(0, pageCount - 1)
    }
    return 0
}

private fun computePageProgression(
    pageIndex: Int,
    pageCount: Int,
): Double =
    if (pageCount > 1) {
        pageIndex.toDouble() / (pageCount - 1).toDouble()
    } else {
        0.0
    }

private fun resolveComicTapAction(
    normalizedX: Float,
    normalizedY: Float,
    config: ReaderGestureConfig,
    mirrorRtl: Boolean,
): ReaderAction {
    val x = (if (mirrorRtl) 1f - normalizedX else normalizedX).coerceIn(0f, 1f)
    val y = normalizedY.coerceIn(0f, 1f)
    val col =
        when {
            x < config.leftSplit -> 0
            x > config.rightSplit -> 2
            else -> 1
        }
    val row =
        when {
            y < config.topSplit -> 0
            y > config.bottomSplit -> 2
            else -> 1
        }
    val cell =
        when (row) {
            0 ->
                when (col) {
                    0 -> TapGridCell.TOP_LEFT
                    1 -> TapGridCell.TOP_CENTER
                    else -> TapGridCell.TOP_RIGHT
                }
            1 ->
                when (col) {
                    0 -> TapGridCell.MIDDLE_LEFT
                    1 -> TapGridCell.MIDDLE_CENTER
                    else -> TapGridCell.MIDDLE_RIGHT
                }
            else ->
                when (col) {
                    0 -> TapGridCell.BOTTOM_LEFT
                    1 -> TapGridCell.BOTTOM_CENTER
                    else -> TapGridCell.BOTTOM_RIGHT
                }
        }
    return config.tapGrid[cell] ?: ReaderAction.NONE
}
