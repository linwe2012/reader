package com.linleon.reader.feature.reader

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowInsetsControllerCompat
import com.composables.icons.lucide.Check
import com.composables.icons.lucide.ChevronDown
import com.composables.icons.lucide.ChevronRight
import com.composables.icons.lucide.ChevronUp
import com.composables.icons.lucide.LayoutGrid
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Minus
import com.composables.icons.lucide.Play
import com.composables.icons.lucide.Plus
import com.composables.icons.lucide.SlidersHorizontal
import com.composables.icons.lucide.Square
import com.composables.icons.lucide.Upload
import com.composables.icons.lucide.X
import com.linleon.reader.core.ui.components.QuietAlertDialog
import com.linleon.reader.core.ui.components.QuietChoicePill
import com.linleon.reader.core.ui.components.QuietGlassSurface
import com.linleon.reader.core.ui.components.QuietGroupCard
import com.linleon.reader.core.ui.components.QuietHairlineDivider
import com.linleon.reader.core.ui.components.QuietSearchBox
import com.linleon.reader.core.ui.components.QuietSegmentedControl
import com.linleon.reader.core.ui.components.QuietSegmentedRow
import com.linleon.reader.core.ui.components.QuietSheetDragHandle
import com.linleon.reader.core.ui.components.QuietSoftSwitch
import com.linleon.reader.core.ui.components.QuietSwitchRow
import com.linleon.reader.core.ui.components.QuietTextInput
import com.linleon.reader.core.ui.components.QuietThinSlider
import com.linleon.reader.core.ui.components.QuietUnderlineTabs
import com.linleon.reader.core.ui.components.adaptedForQuietGlass
import com.linleon.reader.core.ui.components.quietCardRowHighlight
import com.linleon.reader.core.ui.localizedLabel
import com.linleon.reader.core.ui.theme.LocalReaderIsDark
import com.linleon.reader.core.ui.theme.QuietChromeTokens
import com.linleon.reader.core.ui.theme.QuietReaderPalettes
import com.linleon.reader.core.ui.theme.ReaderTheme
import com.linleon.reader.core.ui.theme.ReaderThemeResolver
import com.linleon.reader.feature.reader.pageturn.PageTurnInteractionMode
import com.linleon.reader.feature.reader.pageturn.interactionMode
import com.linleon.reader.feature.reader.style.AvailableFontFamily
import com.linleon.reader.feature.reader.style.SystemFontCatalog
import com.linleon.reader.feature.reader.style.readerBackgroundTexture
import com.linleon.reader.model.BookFormat
import com.linleon.reader.model.ColumnMode
import com.linleon.reader.model.FooterTimeFormat
import com.linleon.reader.model.PageTurnStyle
import com.linleon.reader.model.PublisherColorMode
import com.linleon.reader.model.ReaderSettings
import com.linleon.reader.model.ReadingMode
import com.linleon.reader.model.TextAlignment
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt
import com.linleon.reader.core.ui.R as UiR

/**
 * Embeddable Style (`Aa`) panel for the unified 3-tab bottom drawer in [ReaderScreen].
 * Contains 4 underline sub-tabs: Theme, Font, Layout, and Nav.
 */
@Composable
fun ReaderStyleDrawerContent(
    settings: ReaderSettings,
    chrome: QuietChromeTokens,
    isFixedLayout: Boolean,
    sampleText: String,
    isAutoScrolling: Boolean = false,
    onToggleAutoScroll: (() -> Unit)? = null,
    keepScreenOnRemainingSeconds: Int,
    onExtendKeepScreenOn: () -> Unit,
    onSetKeepScreenOnMinutes: (Int) -> Unit = {},
    onCancelKeepScreenOn: (Boolean) -> Unit,
    onUpdateSettings: ((ReaderSettings) -> ReaderSettings) -> Unit,
    onPickCustomFont: () -> Unit,
    isComicBook: Boolean = false,
    includeMangaTab: Boolean = false,
    onActiveTabChanged: ((Int) -> Unit)? = null,
    onGestureSectionVisibleChanged: (Boolean) -> Unit = {},
    bookId: String? = null,
    bookFormat: BookFormat? = null,
    hasBookThemeOverride: Boolean = false,
    onOpenThemeStudio: (bookId: String?) -> Unit = {},
    onOpenGestureStudio: () -> Unit = {},
    onOpenCustomizeControls: () -> Unit = {},
    onLayoutDragChange: (ActiveLayoutDrag?) -> Unit = {},
    activeLayoutDragMetric: LayoutDragMetric? = null,
    hudGhostAlpha: Float = 1f,
    previewRevealFraction: Float = 0f,
    modifier: Modifier = Modifier,
) {
    val tabs =
        buildList {
            add(stringResource(UiR.string.reader_tab_theme))
            add(stringResource(UiR.string.reader_tab_font))
            add(stringResource(UiR.string.reader_tab_layout))
            add(stringResource(UiR.string.reader_tab_nav))
            if (includeMangaTab) add(stringResource(UiR.string.reader_tab_manga))
        }
    val pagerState = rememberPagerState(initialPage = 0, pageCount = { tabs.size })
    val scope = rememberCoroutineScope()
    val isDraggingLayout = activeLayoutDragMetric != null
    var pagerBoundsInWindow by remember { mutableStateOf<Rect?>(null) }
    LaunchedEffect(pagerState.currentPage) {
        onActiveTabChanged?.invoke(pagerState.currentPage)
        if (pagerState.currentPage != 3 && pagerState.currentPage != 4) {
            onGestureSectionVisibleChanged(false)
        }
    }

    Column(modifier = modifier.fillMaxWidth()) {
        QuietUnderlineTabs(
            labels = tabs,
            selectedIndex = pagerState.currentPage,
            onSelect = { idx -> scope.launch { pagerState.animateScrollToPage(idx) } },
            chrome = chrome,
            modifier =
                Modifier
                    .graphicsLayer { alpha = hudGhostAlpha }
                    .padding(horizontal = 12.dp),
        )
        HorizontalPager(
            state = pagerState,
            userScrollEnabled = !isDraggingLayout,
            modifier =
                Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .onGloballyPositioned { coords ->
                        if (coords.isAttached) {
                            pagerBoundsInWindow = coords.boundsInWindow()
                        }
                    },
            verticalAlignment = Alignment.Top,
        ) { tab ->
            val horizontalPad = if (tab == 2) 14.dp else 16.dp
            val verticalPad = if (tab == 2) 8.dp else 12.dp
            val cardSpacing = if (tab == 2) 8.dp else 10.dp
            Column(
                modifier =
                    Modifier
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState(), enabled = !isDraggingLayout)
                        .padding(horizontal = horizontalPad, vertical = verticalPad),
                verticalArrangement = Arrangement.spacedBy(cardSpacing),
            ) {
                when (tab) {
                    0 ->
                        ReaderThemeTabContent(
                            settings = settings,
                            chrome = chrome,
                            onUpdateSettings = onUpdateSettings,
                            bookId = bookId,
                            hasBookThemeOverride = hasBookThemeOverride,
                            onOpenThemeStudio = onOpenThemeStudio,
                        )
                    1 ->
                        FontTabContent(
                            settings = settings,
                            chrome = chrome,
                            bookId = bookId,
                            bookFormat = bookFormat,
                            isFixedLayout = isFixedLayout,
                            sampleText = sampleText,
                            previewRevealFraction = previewRevealFraction,
                            onUpdateSettings = onUpdateSettings,
                            onPickCustomFont = onPickCustomFont,
                        )
                    2 ->
                        LayoutTabContent(
                            settings = settings,
                            chrome = chrome,
                            bookId = bookId,
                            bookFormat = bookFormat,
                            isFixedLayout = isFixedLayout,
                            onUpdateSettings = onUpdateSettings,
                            onLayoutDragChange = onLayoutDragChange,
                            activeLayoutDragMetric = activeLayoutDragMetric,
                            hudGhostAlpha = hudGhostAlpha,
                        )
                    3 ->
                        NavigationTabContent(
                            settings = settings,
                            chrome = chrome,
                            isComicBook = isComicBook,
                            isAutoScrolling = isAutoScrolling,
                            onToggleAutoScroll = onToggleAutoScroll,
                            keepScreenOnRemainingSeconds = keepScreenOnRemainingSeconds,
                            onExtendKeepScreenOn = onExtendKeepScreenOn,
                            onSetKeepScreenOnMinutes = onSetKeepScreenOnMinutes,
                            onCancelKeepScreenOn = onCancelKeepScreenOn,
                            onUpdateSettings = onUpdateSettings,
                            onOpenGestureStudio = onOpenGestureStudio,
                            onOpenCustomizeControls = onOpenCustomizeControls,
                            viewportBoundsInWindow = pagerBoundsInWindow,
                            onGestureSectionVisibleChanged = onGestureSectionVisibleChanged,
                        )
                    else ->
                        MangaTabContent(
                            settings = settings,
                            chrome = chrome,
                            onUpdateSettings = onUpdateSettings,
                            onOpenGestureStudio = onOpenGestureStudio,
                            viewportBoundsInWindow = pagerBoundsInWindow,
                            onGestureSectionVisibleChanged = onGestureSectionVisibleChanged,
                        )
                }
            }
        }
    }
}

/** Standalone sheet wrapper kept for compatibility if invoked outside the unified drawer. */
@Composable
fun ReaderSettingsSheet(
    settings: ReaderSettings,
    isFixedLayout: Boolean,
    sampleText: String,
    keepScreenOnRemainingSeconds: Int,
    onExtendKeepScreenOn: () -> Unit,
    onSetKeepScreenOnMinutes: (Int) -> Unit = {},
    onCancelKeepScreenOn: (Boolean) -> Unit,
    onUpdateSettings: ((ReaderSettings) -> ReaderSettings) -> Unit,
    onPickCustomFont: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var dragOffsetY by remember { mutableFloatStateOf(0f) }
    var expanded by remember { mutableStateOf(false) }

    val systemDark = LocalReaderIsDark.current
    val resolved = remember(settings, systemDark) { ReaderThemeResolver.resolve(settings, systemDark) }
    val chrome =
        remember(resolved, settings.accentColorHex) {
            QuietReaderPalettes.deriveChrome(resolved.backgroundHex, resolved.textHex, settings.accentColorHex)
        }
    val context = LocalContext.current
    val view = LocalView.current
    val activity = remember(context) { context.findReaderActivity() }
    DisposableEffect(activity, resolved.isDark) {
        val controller = activity?.window?.let { WindowInsetsControllerCompat(it, view) }
        val previousStatusAppearance = controller?.isAppearanceLightStatusBars
        val previousNavigationAppearance = controller?.isAppearanceLightNavigationBars
        controller?.isAppearanceLightStatusBars = !resolved.isDark
        controller?.isAppearanceLightNavigationBars = !resolved.isDark
        onDispose {
            if (controller != null && previousStatusAppearance != null) {
                controller.isAppearanceLightStatusBars = previousStatusAppearance
            }
            if (controller != null && previousNavigationAppearance != null) {
                controller.isAppearanceLightNavigationBars = previousNavigationAppearance
            }
        }
    }
    ReaderTheme(darkTheme = resolved.isDark) {
        BoxWithConstraints(modifier = modifier.fillMaxWidth()) {
            val density = LocalDensity.current
            val topInset = with(density) { WindowInsets.statusBars.getTop(this).toDp() }
            val availableHeight = (maxHeight - topInset).coerceAtLeast(0.dp)
            val availableHeightPx = with(density) { availableHeight.toPx() }
            val targetHeight = availableHeight * if (expanded) 0.90f else 0.56f
            val sheetHeight by animateDpAsState(targetHeight, label = "reader settings sheet height")
            val previewRevealFraction by animateFloatAsState(
                targetValue = if (expanded) 1f else 0f,
                label = "reader settings preview reveal",
            )
            val dragThreshold = with(density) { 64.dp.toPx() }
            var isHandleDragging by remember { mutableStateOf(false) }
            QuietGlassSurface(
                chrome = chrome,
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .height(sheetHeight)
                        .graphicsLayer { translationY = dragOffsetY },
                shape = RoundedCornerShape(topStart = 26.dp, topEnd = 26.dp),
                color = chrome.surface,
                contentColor = chrome.ink,
                tonalElevation = 0.dp,
                shadowElevation = 14.dp,
                isTextOverlay = true,
            ) {
                val chrome = chrome.adaptedForQuietGlass()
                Column(Modifier.fillMaxWidth().navigationBarsPadding()) {
                    Box(
                        modifier =
                            Modifier
                                .fillMaxWidth()
                                .height(28.dp)
                                .pointerInput(expanded, dragThreshold) {
                                    var total = 0f
                                    detectVerticalDragGestures(
                                        onDragStart = {
                                            total = 0f
                                            isHandleDragging = true
                                        },
                                        onDragEnd = {
                                            isHandleDragging = false
                                            if (total < -dragThreshold) {
                                                expanded = true
                                            } else if (total > dragThreshold) {
                                                if (expanded) expanded = false else onDismiss()
                                            }
                                            dragOffsetY = 0f
                                        },
                                        onDragCancel = {
                                            isHandleDragging = false
                                            dragOffsetY = 0f
                                        },
                                        onVerticalDrag = { change, amount ->
                                            total += amount
                                            change.consume()
                                            dragOffsetY =
                                                (dragOffsetY + amount).coerceIn(-availableHeightPx * 0.34f, availableHeightPx * 0.6f)
                                        },
                                    )
                                }.clickable { expanded = !expanded },
                        contentAlignment = Alignment.Center,
                    ) {
                        QuietSheetDragHandle(
                            chrome = chrome,
                            active = isHandleDragging,
                        )
                    }
                    ReaderStyleDrawerContent(
                        settings = settings,
                        chrome = chrome,
                        isFixedLayout = isFixedLayout,
                        sampleText = sampleText,
                        keepScreenOnRemainingSeconds = keepScreenOnRemainingSeconds,
                        onExtendKeepScreenOn = onExtendKeepScreenOn,
                        onSetKeepScreenOnMinutes = onSetKeepScreenOnMinutes,
                        onCancelKeepScreenOn = onCancelKeepScreenOn,
                        onUpdateSettings = onUpdateSettings,
                        onPickCustomFont = onPickCustomFont,
                        previewRevealFraction = previewRevealFraction,
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }
    }
}

@Composable
private fun FontTabContent(
    settings: ReaderSettings,
    chrome: QuietChromeTokens,
    bookId: String? = null,
    bookFormat: BookFormat? = null,
    isFixedLayout: Boolean,
    sampleText: String,
    previewRevealFraction: Float = 0f,
    onUpdateSettings: ((ReaderSettings) -> ReaderSettings) -> Unit,
    onPickCustomFont: () -> Unit,
) {
    if (isFixedLayout) {
        QuietGroupCard(chrome = chrome) {
            Text(
                text = stringResource(UiR.string.reader_typography_disabled),
                style = MaterialTheme.typography.bodyMedium,
                color = chrome.inkMuted,
            )
        }
        return
    }
    var showManageFontsDialog by remember { mutableStateOf(false) }
    val initialFonts =
        remember {
            SystemFontCatalog.builtInFamilies.map { name ->
                AvailableFontFamily(id = name, displayName = name, isSystemDiscovered = false)
            }
        }
    var allFonts by remember { mutableStateOf(initialFonts) }
    LaunchedEffect(settings.customFonts) {
        allFonts =
            withContext(Dispatchers.IO) {
                SystemFontCatalog.listAvailableFonts(settings.customFonts)
            }
    }
    val curatedSet =
        remember(settings.curatedFontFamilies) {
            settings.curatedFontFamilies.map { it.lowercase() }.toSet()
        }
    val curatedVisibleFonts =
        remember(allFonts, curatedSet, settings.fontFamily, settings.customFontId) {
            val customEntries = allFonts.filter { it.isCustom }
            val activeLower = settings.fontFamily.lowercase()
            val curatedEntries =
                allFonts.filter { font ->
                    !font.isCustom &&
                        (
                            font.displayName.lowercase() in curatedSet ||
                                (settings.customFontId == null && font.displayName.lowercase() == activeLower)
                        )
                }
            customEntries + curatedEntries
        }
    val selectedCustom =
        remember(settings.customFonts, settings.customFontId) {
            settings.customFonts.firstOrNull { it.id == settings.customFontId }
        }
    var missingSelected by remember(selectedCustom?.filePath) { mutableStateOf(false) }
    LaunchedEffect(selectedCustom?.filePath) {
        val path = selectedCustom?.filePath
        missingSelected =
            if (path == null) {
                false
            } else {
                withContext(Dispatchers.IO) { !SystemFontCatalog.resolveFontFileExists(path) }
            }
    }
    val isSystemDark = LocalReaderIsDark.current
    val palette = remember(settings, isSystemDark) { ReaderThemeResolver.resolve(settings, systemIsDark = isSystemDark) }
    val previewFontFamily =
        remember(settings.fontFamily, selectedCustom) {
            SystemFontCatalog.resolveComposeFontFamily(settings.fontFamily, selectedCustom)
        }
    var draftFontScale by remember(settings.sanitizedFontSizeScale) { mutableFloatStateOf(settings.sanitizedFontSizeScale) }
    var draftFontWeight by remember(settings.sanitizedFontWeight) { mutableFloatStateOf(settings.sanitizedFontWeight.toFloat()) }
    val displayWeight =
        ((draftFontWeight / WEIGHT_STEP).roundToInt() * WEIGHT_STEP)
            .coerceIn(ReaderSettings.MIN_FONT_WEIGHT, ReaderSettings.MAX_FONT_WEIGHT)
    val clampedReveal = previewRevealFraction.coerceIn(0f, 1f)

    // Group animated preview + Typeface card together so collapsing preview adds zero spacing jump.
    Column(modifier = Modifier.fillMaxWidth()) {
        if (clampedReveal > PREVIEW_REVEAL_EPSILON) {
            Box(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .clipToBounds()
                        .layout { measurable, constraints ->
                            val placeable = measurable.measure(constraints)
                            val scaledHeight = (placeable.height * clampedReveal).roundToInt()
                            layout(placeable.width, scaledHeight) {
                                placeable.placeRelative(0, 0)
                            }
                        }.graphicsLayer { alpha = clampedReveal }
                        .padding(bottom = 10.dp),
            ) {
                Box(
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .readerBackgroundTexture(
                                baseColor = palette.backgroundColor,
                                texture = settings.backgroundTexture,
                                intensity = settings.sanitizedTextureIntensity,
                                isDark = palette.isDark,
                                customTexture = settings.activeCustomTexture,
                            ).border(1.dp, chrome.border, RoundedCornerShape(14.dp))
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                ) {
                    Text(
                        text = sampleText.ifBlank { stringResource(UiR.string.reader_font_preview_sample) },
                        color = palette.textColor,
                        fontFamily = previewFontFamily,
                        fontWeight = FontWeight(displayWeight),
                        fontSize = (SAMPLE_BASE_SP * draftFontScale).coerceIn(12f, 28f).sp,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
        if (missingSelected) {
            Text(
                text = stringResource(UiR.string.reader_imported_font_missing),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.error,
                modifier = Modifier.padding(bottom = 8.dp),
            )
        }

        // Horizontal Font Cards + Import Card (clean on sheet canvas)
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(stringResource(UiR.string.reader_typeface), style = MaterialTheme.typography.titleSmall, color = chrome.ink)
                Text(settings.fontFamily, style = MaterialTheme.typography.labelMedium, color = chrome.inkMuted)
            }
            val typefaceListState = rememberLazyListState()
            val showLeftFade by remember { derivedStateOf { typefaceListState.canScrollBackward } }
            val showRightFade by remember { derivedStateOf { typefaceListState.canScrollForward } }
            val leftFadeAlpha by animateFloatAsState(
                targetValue = if (showLeftFade) 1f else 0f,
                animationSpec = tween(durationMillis = EDGE_FADE_ANIM_MS),
                label = "typeface left edge fade",
            )
            val rightFadeAlpha by animateFloatAsState(
                targetValue = if (showRightFade) 1f else 0f,
                animationSpec = tween(durationMillis = EDGE_FADE_ANIM_MS),
                label = "typeface right edge fade",
            )
            BoxWithConstraints(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .layout { measurable, constraints ->
                            val bleedPx = TYPEFACE_RIGHT_BLEED_DP.dp.roundToPx()
                            val maxW =
                                if (constraints.hasBoundedWidth) {
                                    constraints.maxWidth + bleedPx
                                } else {
                                    constraints.maxWidth
                                }
                            val minW = (constraints.minWidth + bleedPx).coerceAtMost(maxW)
                            val placeable = measurable.measure(constraints.copy(minWidth = minW, maxWidth = maxW))
                            layout(width = (placeable.width - bleedPx).coerceAtLeast(0), height = placeable.height) {
                                placeable.placeRelative(x = 0, y = 0)
                            }
                        },
            ) {
                val cardGap = TYPEFACE_CARD_GAP_DP.dp
                val cardWidth =
                    ((maxWidth - cardGap * 3) / TYPEFACE_PEEK_VISIBLE_CARDS)
                        .coerceIn(TYPEFACE_CARD_MIN_WIDTH_DP.dp, TYPEFACE_CARD_MAX_WIDTH_DP.dp)
                LazyRow(
                    state = typefaceListState,
                    horizontalArrangement = Arrangement.spacedBy(cardGap),
                    contentPadding = PaddingValues(end = TYPEFACE_RIGHT_BLEED_DP.dp),
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .graphicsLayer(compositingStrategy = CompositingStrategy.Offscreen)
                            .drawWithContent {
                                drawContent()
                                val fadePx = TYPEFACE_EDGE_FADE_DP.dp.toPx().coerceAtMost(size.width * 0.25f)
                                if (fadePx > 0f && leftFadeAlpha > PREVIEW_REVEAL_EPSILON) {
                                    drawRect(
                                        brush =
                                            Brush.horizontalGradient(
                                                colors = listOf(Color.Black.copy(alpha = 1f - leftFadeAlpha), Color.Black),
                                                startX = 0f,
                                                endX = fadePx,
                                            ),
                                        topLeft = Offset.Zero,
                                        size = Size(fadePx, size.height),
                                        blendMode = BlendMode.DstIn,
                                    )
                                }
                                if (fadePx > 0f && rightFadeAlpha > PREVIEW_REVEAL_EPSILON) {
                                    val startX = size.width - fadePx
                                    drawRect(
                                        brush =
                                            Brush.horizontalGradient(
                                                colors = listOf(Color.Black, Color.Black.copy(alpha = 1f - rightFadeAlpha)),
                                                startX = startX,
                                                endX = size.width,
                                            ),
                                        topLeft = Offset(startX, 0f),
                                        size = Size(fadePx, size.height),
                                        blendMode = BlendMode.DstIn,
                                    )
                                }
                            },
                ) {
                    items(curatedVisibleFonts, key = { it.id }) { font ->
                        val isSelected =
                            if (font.isCustom) {
                                settings.customFontId == font.customFontId
                            } else {
                                settings.customFontId == null && settings.fontFamily == font.displayName
                            }
                        val itemCustom =
                            remember(settings.customFonts, font.customFontId) {
                                settings.customFonts.firstOrNull { it.id == font.customFontId }
                            }
                        val itemFontFamily =
                            remember(font.displayName, itemCustom) {
                                SystemFontCatalog.resolveComposeFontFamily(font.displayName, itemCustom)
                            }
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = Color.Transparent,
                            border =
                                BorderStroke(
                                    width = if (isSelected) 1.5.dp else 1.dp,
                                    color = if (isSelected) chrome.accent else chrome.borderSubtle,
                                ),
                            modifier =
                                Modifier
                                    .width(cardWidth)
                                    .clip(RoundedCornerShape(14.dp))
                                    .clickable {
                                        onUpdateSettings {
                                            if (font.isCustom && font.available) {
                                                it
                                                    .copy(
                                                        fontFamily = font.displayName,
                                                        customFontId = font.customFontId,
                                                    ).withPublisherStylesForBook(bookId, bookFormat, false)
                                            } else {
                                                it
                                                    .copy(
                                                        fontFamily = if (font.available) font.displayName else "System Serif",
                                                        customFontId = null,
                                                    ).withPublisherStylesForBook(bookId, bookFormat, false)
                                            }
                                        }
                                    },
                        ) {
                            Column(
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 10.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                Text(
                                    text = "Aa",
                                    fontFamily = itemFontFamily,
                                    fontSize = 19.sp,
                                    fontWeight = FontWeight.Medium,
                                    color = chrome.ink,
                                )
                                Text(
                                    text = font.displayName,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (isSelected) chrome.ink else chrome.inkMuted,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                    item(key = "manage-fonts-card") {
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = Color.Transparent,
                            border = null,
                            modifier =
                                Modifier
                                    .width(cardWidth)
                                    .clip(RoundedCornerShape(14.dp))
                                    .drawBehind {
                                        val strokeWidthPx = 1.25.dp.toPx()
                                        val halfStroke = strokeWidthPx / 2f
                                        val radiusPx = 14.dp.toPx()
                                        drawRoundRect(
                                            color = chrome.inkMuted.copy(alpha = 0.55f),
                                            topLeft = Offset(halfStroke, halfStroke),
                                            size = Size(size.width - strokeWidthPx, size.height - strokeWidthPx),
                                            cornerRadius = CornerRadius(radiusPx, radiusPx),
                                            style =
                                                Stroke(
                                                    width = strokeWidthPx,
                                                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(5.dp.toPx(), 4.dp.toPx()), 0f),
                                                    cap = StrokeCap.Round,
                                                ),
                                        )
                                    }.clickable { showManageFontsDialog = true },
                        ) {
                            Column(
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 10.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                Icon(
                                    Lucide.Plus,
                                    contentDescription = stringResource(UiR.string.reader_add_manage_fonts),
                                    tint = chrome.accent,
                                    modifier = Modifier.size(22.dp),
                                )
                                Text(
                                    text = stringResource(UiR.string.action_add),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = chrome.inkMuted,
                                    maxLines = 1,
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    if (showManageFontsDialog) {
        ManageFontsDialog(
            allFonts = allFonts,
            settings = settings,
            chrome = chrome,
            onDismiss = { showManageFontsDialog = false },
            onToggleCurated = { fontName ->
                onUpdateSettings { current ->
                    val existing = current.curatedFontFamilies
                    val isInList = existing.any { it.equals(fontName, ignoreCase = true) }
                    if (isInList) {
                        val remaining = existing.filterNot { it.equals(fontName, ignoreCase = true) }
                        if (remaining.isEmpty()) {
                            current
                        } else {
                            val removedActive =
                                current.customFontId == null && current.fontFamily.equals(fontName, ignoreCase = true)
                            current.copy(
                                curatedFontFamilies = remaining,
                                fontFamily = if (removedActive) remaining.first() else current.fontFamily,
                            )
                        }
                    } else {
                        current.copy(curatedFontFamilies = existing + fontName)
                    }
                }
            },
            onSelectFont = { font ->
                onUpdateSettings { current ->
                    if (font.isCustom && font.available) {
                        current
                            .copy(
                                fontFamily = font.displayName,
                                customFontId = font.customFontId,
                            ).withPublisherStylesForBook(bookId, bookFormat, false)
                    } else {
                        val updatedCurated =
                            if (current.curatedFontFamilies.any { it.equals(font.displayName, ignoreCase = true) }) {
                                current.curatedFontFamilies
                            } else {
                                current.curatedFontFamilies + font.displayName
                            }
                        current
                            .copy(
                                fontFamily = if (font.available) font.displayName else "System Serif",
                                customFontId = null,
                                curatedFontFamilies = updatedCurated,
                            ).withPublisherStylesForBook(bookId, bookFormat, false)
                    }
                }
            },
            onImportFont = {
                showManageFontsDialog = false
                onPickCustomFont()
            },
        )
    }

    // Size & Weight Card (dynamically measured column widths for current locale & font scale)
    val fontSizeLabel = stringResource(UiR.string.reader_font_size_short)
    val fontWeightLabel = stringResource(UiR.string.reader_font_weight_short)
    val compactLabelStyle = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium)
    val compactValueStyle = MaterialTheme.typography.labelMedium
    val sizeCardLabelWidth = rememberMaxTextWidthDp(listOf(fontSizeLabel, fontWeightLabel), compactLabelStyle)
    val sizeCardValueWidth =
        rememberMaxTextWidthDp(
            listOf(
                "${(ReaderSettings.MAX_FONT_SCALE * PERCENT_SCALE).roundToInt()}%",
                "${ReaderSettings.MAX_FONT_WEIGHT}",
            ),
            compactValueStyle,
        )
    CompactStepperSliderRow(
        label = fontSizeLabel,
        valueText = "${(draftFontScale * PERCENT_SCALE).roundToInt()}%",
        value = draftFontScale,
        valueRange = ReaderSettings.MIN_FONT_SCALE..ReaderSettings.MAX_FONT_SCALE,
        defaultValue = ReaderSettings.DEFAULT_FONT_SCALE,
        step = FONT_SCALE_STEP,
        onValueChange = { draftFontScale = it },
        onValueChangeFinished = {
            val committed = draftFontScale
            onUpdateSettings { it.copy(fontSizeScale = committed) }
        },
        onStepCommit = { next ->
            draftFontScale = next
            onUpdateSettings { it.copy(fontSizeScale = next) }
        },
        chrome = chrome,
        labelWidth = sizeCardLabelWidth,
        valueWidth = sizeCardValueWidth,
    )
    CompactStepperSliderRow(
        label = fontWeightLabel,
        valueText = "$displayWeight",
        value = draftFontWeight,
        valueRange = ReaderSettings.MIN_FONT_WEIGHT.toFloat()..ReaderSettings.MAX_FONT_WEIGHT.toFloat(),
        defaultValue = ReaderSettings.DEFAULT_FONT_WEIGHT.toFloat(),
        step = WEIGHT_STEP.toFloat(),
        onValueChange = { draftFontWeight = it },
        onValueChangeFinished = {
            val committed = ((draftFontWeight / WEIGHT_STEP).roundToInt() * WEIGHT_STEP)
            onUpdateSettings { it.copy(fontWeight = committed).withPublisherStylesForBook(bookId, bookFormat, false) }
        },
        onStepCommit = { next ->
            val snapped =
                ((next / WEIGHT_STEP).roundToInt() * WEIGHT_STEP)
                    .coerceIn(ReaderSettings.MIN_FONT_WEIGHT, ReaderSettings.MAX_FONT_WEIGHT)
            draftFontWeight = snapped.toFloat()
            onUpdateSettings { it.copy(fontWeight = snapped).withPublisherStylesForBook(bookId, bookFormat, false) }
        },
        chrome = chrome,
        labelWidth = sizeCardLabelWidth,
        valueWidth = sizeCardValueWidth,
    )
    val publisherStylesSubtitle =
        if (!bookId.isNullOrBlank()) {
            if (settings.hasBookPublisherStyleOverride(bookId)) {
                stringResource(UiR.string.reader_publisher_style_custom_book)
            } else {
                when (bookFormat) {
                    BookFormat.EPUB ->
                        stringResource(
                            UiR.string.reader_publisher_style_using_format_default,
                            stringResource(UiR.string.reader_publisher_style_format_epub),
                        )
                    BookFormat.AZW3 ->
                        stringResource(
                            UiR.string.reader_publisher_style_using_format_default,
                            stringResource(UiR.string.reader_publisher_style_format_azw3),
                        )
                    else -> stringResource(UiR.string.reader_publisher_style_using_default)
                }
            }
        } else {
            null
        }
    val publisherStylesEnabled = settings.publisherStylesFor(bookId, bookFormat)
    QuietSwitchRow(
        title = stringResource(UiR.string.reader_respect_publisher),
        subtitle = publisherStylesSubtitle,
        checked = publisherStylesEnabled,
        onCheckedChange = { enabled ->
            onUpdateSettings { it.withPublisherStylesForBook(bookId, bookFormat, enabled) }
        },
        chrome = chrome,
        fullBleedInCard = false,
    )
    AnimatedVisibility(visible = publisherStylesEnabled) {
        val colorModes = PublisherColorMode.entries
        QuietSegmentedRow(
            title = stringResource(UiR.string.reader_publisher_colors),
            items =
                listOf(
                    stringResource(UiR.string.reader_publisher_color_off),
                    stringResource(UiR.string.reader_publisher_color_theme),
                    stringResource(UiR.string.reader_publisher_color_original),
                ),
            selectedIndex = colorModes.indexOf(settings.publisherColorMode).coerceAtLeast(0),
            onSelect = { idx ->
                val selectedMode = colorModes.getOrElse(idx) { PublisherColorMode.ADAPT_TO_THEME }
                onUpdateSettings { it.copy(publisherColorMode = selectedMode) }
            },
            chrome = chrome,
        )
    }

    // Collapsible Chapter Headings Card
    var headingsExpanded by remember { mutableStateOf(false) }
    var draftHeadingScale by remember(settings.sanitizedHeadingSizeScale) {
        mutableFloatStateOf(settings.sanitizedHeadingSizeScale)
    }
    var draftHeadingTopLines by remember(settings.sanitizedChapterTitleTopMarginLines) {
        mutableFloatStateOf(settings.sanitizedChapterTitleTopMarginLines)
    }
    var draftHeadingBottomLines by remember(settings.sanitizedChapterTitleBottomMarginLines) {
        mutableFloatStateOf(settings.sanitizedChapterTitleBottomMarginLines)
    }
    val boldSummary =
        stringResource(if (settings.headingBold) UiR.string.reader_heading_bold_short else UiR.string.reader_heading_regular_short)
    val headingPctSummary = "${(draftHeadingScale * PERCENT_SCALE).roundToInt()}%"
    val headingTopSummary = stringResource(UiR.string.reader_heading_top_summary, formatMarginLines(draftHeadingTopLines))
    val headingSizeLabel = stringResource(UiR.string.reader_heading_size_short)
    val headingTopLabel = stringResource(UiR.string.reader_heading_top_short)
    val headingBottomLabel = stringResource(UiR.string.reader_heading_bottom_short)
    val headingCardLabelWidth =
        rememberMaxTextWidthDp(listOf(headingSizeLabel, headingTopLabel, headingBottomLabel), compactLabelStyle)
    val sampleLinesValue = stringResource(UiR.string.reader_margin_lines_value, "3.5")
    val headingCardValueWidth =
        rememberMaxTextWidthDp(
            listOf(
                "${(ReaderSettings.MAX_HEADING_SIZE_SCALE * PERCENT_SCALE).roundToInt()}%",
                sampleLinesValue,
            ),
            compactValueStyle,
        )
    QuietGroupCard(chrome = chrome) {
        Row(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .quietCardRowHighlight(
                        chrome = chrome,
                        onClick = { headingsExpanded = !headingsExpanded },
                    ).padding(vertical = 2.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = stringResource(UiR.string.reader_chapter_headings),
                style = MaterialTheme.typography.titleSmall,
                color = chrome.ink,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Row(
                modifier = Modifier.weight(1f),
                horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.End),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "$boldSummary · $headingPctSummary · $headingTopSummary",
                    style = MaterialTheme.typography.labelMedium,
                    color = chrome.inkMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                Icon(
                    imageVector = if (headingsExpanded) Lucide.ChevronUp else Lucide.ChevronDown,
                    contentDescription = null,
                    tint = chrome.inkMuted,
                    modifier = Modifier.size(16.dp),
                )
            }
        }
        AnimatedVisibility(visible = headingsExpanded) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                QuietSwitchRow(
                    title = stringResource(UiR.string.reader_bold_headings),
                    checked = settings.headingBold,
                    onCheckedChange = { enabled -> onUpdateSettings { it.copy(headingBold = enabled) } },
                    chrome = chrome,
                )
                CompactStepperSliderRow(
                    label = headingSizeLabel,
                    valueText = "${(draftHeadingScale * PERCENT_SCALE).roundToInt()}%",
                    value = draftHeadingScale,
                    valueRange = ReaderSettings.MIN_HEADING_SIZE_SCALE..ReaderSettings.MAX_HEADING_SIZE_SCALE,
                    defaultValue = ReaderSettings.DEFAULT_HEADING_SIZE_SCALE,
                    step = FONT_SCALE_STEP,
                    onValueChange = { draftHeadingScale = it },
                    onValueChangeFinished = {
                        val committed = draftHeadingScale
                        onUpdateSettings { it.copy(headingSizeScale = committed) }
                    },
                    onStepCommit = { next ->
                        draftHeadingScale = next
                        onUpdateSettings { it.copy(headingSizeScale = next) }
                    },
                    chrome = chrome,
                    labelWidth = headingCardLabelWidth,
                    valueWidth = headingCardValueWidth,
                )
                CompactStepperSliderRow(
                    label = headingTopLabel,
                    valueText = stringResource(UiR.string.reader_margin_lines_value, formatMarginLines(draftHeadingTopLines)),
                    value = draftHeadingTopLines,
                    valueRange = 0f..ReaderSettings.MAX_CHAPTER_TITLE_TOP_MARGIN_LINES,
                    defaultValue = ReaderSettings.DEFAULT_CHAPTER_TITLE_TOP_MARGIN_LINES,
                    step = HEADING_MARGIN_STEP,
                    onValueChange = { draftHeadingTopLines = (it * 2f).roundToInt() / 2f },
                    onValueChangeFinished = {
                        val committed = draftHeadingTopLines
                        onUpdateSettings { it.copy(chapterTitleTopMarginLines = committed) }
                    },
                    onStepCommit = { next ->
                        val snapped = (next * 2f).roundToInt() / 2f
                        draftHeadingTopLines = snapped
                        onUpdateSettings { it.copy(chapterTitleTopMarginLines = snapped) }
                    },
                    chrome = chrome,
                    labelWidth = headingCardLabelWidth,
                    valueWidth = headingCardValueWidth,
                )
                CompactStepperSliderRow(
                    label = headingBottomLabel,
                    valueText = stringResource(UiR.string.reader_margin_lines_value, formatMarginLines(draftHeadingBottomLines)),
                    value = draftHeadingBottomLines,
                    valueRange = 0f..ReaderSettings.MAX_CHAPTER_TITLE_BOTTOM_MARGIN_LINES,
                    defaultValue = ReaderSettings.DEFAULT_CHAPTER_TITLE_BOTTOM_MARGIN_LINES,
                    step = HEADING_MARGIN_STEP,
                    onValueChange = { draftHeadingBottomLines = (it * 2f).roundToInt() / 2f },
                    onValueChangeFinished = {
                        val committed = draftHeadingBottomLines
                        onUpdateSettings { it.copy(chapterTitleBottomMarginLines = committed) }
                    },
                    onStepCommit = { next ->
                        val snapped = (next * 2f).roundToInt() / 2f
                        draftHeadingBottomLines = snapped
                        onUpdateSettings { it.copy(chapterTitleBottomMarginLines = snapped) }
                    },
                    chrome = chrome,
                    labelWidth = headingCardLabelWidth,
                    valueWidth = headingCardValueWidth,
                )
            }
        }
    }
}

@Composable
private fun rememberMaxTextWidthDp(
    texts: List<String>,
    style: TextStyle,
): Dp {
    val textMeasurer = rememberTextMeasurer()
    val density = LocalDensity.current
    return remember(texts, style, density) {
        val maxPx = texts.maxOfOrNull { textMeasurer.measure(text = it, style = style, maxLines = 1).size.width } ?: 0
        with(density) { maxPx.toDp() + 2.dp }
    }
}

@Composable
private fun CompactStepperSliderRow(
    label: String,
    valueText: String,
    value: Float,
    valueRange: ClosedFloatingPointRange<Float>,
    defaultValue: Float,
    step: Float,
    onValueChange: (Float) -> Unit,
    onValueChangeFinished: () -> Unit,
    onStepCommit: (Float) -> Unit,
    chrome: QuietChromeTokens,
    labelWidth: Dp,
    valueWidth: Dp,
    bipolarOrigin: Float? = null,
    onDragStateChange: ((Boolean) -> Unit)? = null,
    buttonSize: Dp = STEPPER_BUTTON_SIZE_DP.dp,
    sliderHeight: Dp = 34.dp,
    valueColor: Color = chrome.inkMuted,
    valueFontWeight: FontWeight = FontWeight.Normal,
    modifier: Modifier = Modifier,
) {
    val canDecrease = value > valueRange.start + STEP_EPSILON
    val canIncrease = value < valueRange.endInclusive - STEP_EPSILON
    val buttonBg = chrome.ink.copy(alpha = if (chrome.isDark) 0.10f else 0.06f)
    BoxWithConstraints(modifier = modifier.fillMaxWidth()) {
        val singleLineOverhead = labelWidth + valueWidth + (buttonSize * 2) + (COMPACT_ROW_GAP_DP.dp * 4)
        val fitsSingleLine = maxWidth - singleLineOverhead >= MIN_COMPACT_SLIDER_WIDTH_DP.dp
        if (fitsSingleLine) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(COMPACT_ROW_GAP_DP.dp),
            ) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Medium,
                    color = chrome.ink,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.width(labelWidth),
                )
                CompactStepperButton(
                    icon = Lucide.Minus,
                    contentDescription = stringResource(UiR.string.tts_decrease_cd, label),
                    enabled = canDecrease,
                    buttonBg = buttonBg,
                    chrome = chrome,
                    buttonSize = buttonSize,
                    onClick = { onStepCommit((value - step).coerceIn(valueRange.start, valueRange.endInclusive)) },
                )
                QuietThinSlider(
                    value = value,
                    onValueChange = onValueChange,
                    onDragStateChange = onDragStateChange,
                    onValueChangeFinished = onValueChangeFinished,
                    chrome = chrome,
                    valueRange = valueRange,
                    defaultValue = defaultValue,
                    bipolarOrigin = bipolarOrigin,
                    height = sliderHeight,
                    modifier = Modifier.weight(1f),
                )
                CompactStepperButton(
                    icon = Lucide.Plus,
                    contentDescription = stringResource(UiR.string.tts_increase_cd, label),
                    enabled = canIncrease,
                    buttonBg = buttonBg,
                    chrome = chrome,
                    buttonSize = buttonSize,
                    onClick = { onStepCommit((value + step).coerceIn(valueRange.start, valueRange.endInclusive)) },
                )
                Text(
                    text = valueText,
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = valueFontWeight,
                    color = valueColor,
                    textAlign = TextAlign.End,
                    maxLines = 1,
                    modifier = Modifier.width(valueWidth),
                )
            }
        } else {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                QuietSliderLabelRow(label = label, valueText = valueText, chrome = chrome)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(COMPACT_ROW_GAP_DP.dp),
                ) {
                    CompactStepperButton(
                        icon = Lucide.Minus,
                        contentDescription = stringResource(UiR.string.tts_decrease_cd, label),
                        enabled = canDecrease,
                        buttonBg = buttonBg,
                        chrome = chrome,
                        buttonSize = buttonSize,
                        onClick = { onStepCommit((value - step).coerceIn(valueRange.start, valueRange.endInclusive)) },
                    )
                    QuietThinSlider(
                        value = value,
                        onValueChange = onValueChange,
                        onDragStateChange = onDragStateChange,
                        onValueChangeFinished = onValueChangeFinished,
                        chrome = chrome,
                        valueRange = valueRange,
                        defaultValue = defaultValue,
                        bipolarOrigin = bipolarOrigin,
                        height = sliderHeight,
                        modifier = Modifier.weight(1f),
                    )
                    CompactStepperButton(
                        icon = Lucide.Plus,
                        contentDescription = stringResource(UiR.string.tts_increase_cd, label),
                        enabled = canIncrease,
                        buttonBg = buttonBg,
                        chrome = chrome,
                        buttonSize = buttonSize,
                        onClick = { onStepCommit((value + step).coerceIn(valueRange.start, valueRange.endInclusive)) },
                    )
                }
            }
        }
    }
}

@Composable
private fun CompactStepperButton(
    icon: ImageVector,
    contentDescription: String,
    enabled: Boolean,
    buttonBg: Color,
    chrome: QuietChromeTokens,
    onClick: () -> Unit,
    buttonSize: Dp = STEPPER_BUTTON_SIZE_DP.dp,
) {
    Box(
        modifier =
            Modifier
                .size(buttonSize)
                .clip(RoundedCornerShape(10.dp))
                .background(buttonBg)
                .clickable(enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = chrome.ink.copy(alpha = if (enabled) 1f else DISABLED_ICON_ALPHA),
            modifier = Modifier.size(14.dp),
        )
    }
}

private fun formatMarginLines(lines: Float): String {
    val snapped = (lines * 2f).roundToInt() / 2f
    return if (snapped % 1f == 0f) "${snapped.toInt()}" else "%.1f".format(java.util.Locale.US, snapped)
}

@Composable
private fun LayoutTabContent(
    settings: ReaderSettings,
    chrome: QuietChromeTokens,
    bookId: String? = null,
    bookFormat: BookFormat? = null,
    isFixedLayout: Boolean,
    onUpdateSettings: ((ReaderSettings) -> ReaderSettings) -> Unit,
    onLayoutDragChange: (ActiveLayoutDrag?) -> Unit = {},
    activeLayoutDragMetric: LayoutDragMetric? = null,
    hudGhostAlpha: Float = 1f,
) {
    DisposableEffect(Unit) {
        onDispose { onLayoutDragChange(null) }
    }
    if (isFixedLayout) {
        QuietGroupCard(chrome = chrome) {
            Text(
                text = stringResource(UiR.string.reader_layout_disabled),
                style = MaterialTheme.typography.bodyMedium,
                color = chrome.inkMuted,
            )
        }
        return
    }
    var draftLineHeight by remember(settings.sanitizedLineHeight) { mutableFloatStateOf(settings.sanitizedLineHeight) }
    var draftParagraphSpacing by remember(
        settings.sanitizedParagraphSpacingEm,
    ) { mutableFloatStateOf(settings.sanitizedParagraphSpacingEm) }
    var draftLetterSpacing by remember(settings.sanitizedLetterSpacingEm) { mutableFloatStateOf(settings.sanitizedLetterSpacingEm) }
    var draftHMargin by remember(
        settings.sanitizedHorizontalMarginDp,
    ) { mutableFloatStateOf(settings.sanitizedHorizontalMarginDp.toFloat()) }
    var draftVMargin by remember(settings.sanitizedVerticalMarginDp) { mutableFloatStateOf(settings.sanitizedVerticalMarginDp.toFloat()) }
    var draggingMetric by remember { mutableStateOf<LayoutDragMetric?>(null) }

    val lineLabel = stringResource(UiR.string.reader_line_height_short)
    val paraLabel = stringResource(UiR.string.reader_paragraph_short)
    val letterLabel = stringResource(UiR.string.reader_char_gap_short)
    val hMarginLabel = stringResource(UiR.string.reader_side_margin_short)
    val vMarginLabel = stringResource(UiR.string.reader_top_margin_short)

    val lineRange = ReaderSettings.MIN_LINE_HEIGHT..ReaderSettings.MAX_LINE_HEIGHT
    val paraRange = 0f..ReaderSettings.MAX_PARAGRAPH_SPACING
    val letterRange = ReaderSettings.MIN_LETTER_SPACING..ReaderSettings.MAX_LETTER_SPACING
    val marginRange = ReaderSettings.MIN_MARGIN_DP.toFloat()..ReaderSettings.MAX_MARGIN_DP.toFloat()

    val compactLabelStyle = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium)
    val compactValueStyle = MaterialTheme.typography.labelMedium
    val sliderLabelWidth =
        rememberMaxTextWidthDp(
            listOf(lineLabel, paraLabel, letterLabel, hMarginLabel, vMarginLabel),
            compactLabelStyle,
        )
    val sliderValueWidth =
        rememberMaxTextWidthDp(
            listOf("2.40", "1.50em", "-0.05em", "40dp"),
            compactValueStyle,
        )
    val cardBorder = BorderStroke(1.dp, chrome.borderSubtle)

    fun fractionOf(
        value: Float,
        range: ClosedFloatingPointRange<Float>,
    ): Float = ((value - range.start) / (range.endInclusive - range.start).coerceAtLeast(0.0001f)).coerceIn(0f, 1f)

    fun buildDragState(
        metric: LayoutDragMetric,
        value: Float,
    ): ActiveLayoutDrag =
        when (metric) {
            LayoutDragMetric.LINE_HEIGHT ->
                ActiveLayoutDrag(
                    metric = metric,
                    label = lineLabel,
                    valueText = "%.2f".format(value),
                    fraction = fractionOf(value, lineRange),
                    defaultFraction = fractionOf(ReaderSettings.DEFAULT_LINE_HEIGHT, lineRange),
                )
            LayoutDragMetric.PARAGRAPH_SPACING ->
                ActiveLayoutDrag(
                    metric = metric,
                    label = paraLabel,
                    valueText = "${"%.2f".format(value)}em",
                    fraction = fractionOf(value, paraRange),
                    defaultFraction = fractionOf(ReaderSettings.DEFAULT_PARAGRAPH_SPACING, paraRange),
                )
            LayoutDragMetric.LETTER_SPACING ->
                ActiveLayoutDrag(
                    metric = metric,
                    label = letterLabel,
                    valueText = "${"%.2f".format(value)}em",
                    fraction = fractionOf(value, letterRange),
                    defaultFraction = fractionOf(0f, letterRange),
                    bipolarOriginFraction = fractionOf(0f, letterRange),
                )
            LayoutDragMetric.HORIZONTAL_MARGIN ->
                ActiveLayoutDrag(
                    metric = metric,
                    label = hMarginLabel,
                    valueText = "${value.roundToInt()}dp",
                    fraction = fractionOf(value, marginRange),
                    defaultFraction = fractionOf(ReaderSettings.DEFAULT_HORIZONTAL_MARGIN_DP.toFloat(), marginRange),
                )
            LayoutDragMetric.VERTICAL_MARGIN ->
                ActiveLayoutDrag(
                    metric = metric,
                    label = vMarginLabel,
                    valueText = "${value.roundToInt()}dp",
                    fraction = fractionOf(value, marginRange),
                    defaultFraction = fractionOf(ReaderSettings.DEFAULT_VERTICAL_MARGIN_DP.toFloat(), marginRange),
                )
        }

    fun spotlightRowModifier(metric: LayoutDragMetric): Modifier {
        val isActive = activeLayoutDragMetric == metric
        val rowAlpha = if (activeLayoutDragMetric == null || isActive) 1f else hudGhostAlpha
        val pillVisibility = (1f - hudGhostAlpha).coerceIn(0f, 1f)
        val pillModifier =
            if (isActive && pillVisibility > 0.01f) {
                Modifier.drawBehind {
                    val bleedX = 8.dp.toPx()
                    val bleedY = 4.dp.toPx()
                    val corner = CornerRadius(14.dp.toPx(), 14.dp.toPx())
                    val topLeft = Offset(-bleedX, -bleedY)
                    val rectSize = Size(size.width + bleedX * 2f, size.height + bleedY * 2f)
                    drawRoundRect(
                        color = chrome.surface.copy(alpha = 0.90f * pillVisibility),
                        topLeft = topLeft,
                        size = rectSize,
                        cornerRadius = corner,
                    )
                    drawRoundRect(
                        color = chrome.border.copy(alpha = 0.85f * pillVisibility),
                        topLeft = topLeft,
                        size = rectSize,
                        cornerRadius = corner,
                        style = Stroke(width = 1.dp.toPx()),
                    )
                }
            } else {
                Modifier
            }
        return Modifier.graphicsLayer { alpha = rowAlpha }.then(pillModifier)
    }

    QuietGroupCard(
        chrome = chrome,
        containerAlpha = hudGhostAlpha,
        border = cardBorder,
        horizontalPadding = 12.dp,
        verticalPadding = 8.dp,
        itemSpacing = 4.dp,
    ) {
        val lineActive = activeLayoutDragMetric == LayoutDragMetric.LINE_HEIGHT
        CompactStepperSliderRow(
            label = lineLabel,
            valueText = "%.2f".format(draftLineHeight),
            value = draftLineHeight,
            valueRange = lineRange,
            defaultValue = ReaderSettings.DEFAULT_LINE_HEIGHT,
            step = LAYOUT_LINE_HEIGHT_STEP,
            onValueChange = { next ->
                draftLineHeight = next
                onUpdateSettings { it.copy(lineHeight = next).withPublisherStylesForBook(bookId, bookFormat, false) }
                if (draggingMetric == LayoutDragMetric.LINE_HEIGHT) {
                    onLayoutDragChange(buildDragState(LayoutDragMetric.LINE_HEIGHT, next))
                }
            },
            onDragStateChange = { dragging ->
                draggingMetric = if (dragging) LayoutDragMetric.LINE_HEIGHT else null
                onLayoutDragChange(if (dragging) buildDragState(LayoutDragMetric.LINE_HEIGHT, draftLineHeight) else null)
            },
            onValueChangeFinished = {
                val committed = draftLineHeight
                onUpdateSettings { it.copy(lineHeight = committed).withPublisherStylesForBook(bookId, bookFormat, false) }
            },
            onStepCommit = { next ->
                draftLineHeight = next
                onUpdateSettings { it.copy(lineHeight = next).withPublisherStylesForBook(bookId, bookFormat, false) }
            },
            chrome = chrome,
            labelWidth = sliderLabelWidth,
            valueWidth = sliderValueWidth,
            buttonSize = LAYOUT_STEPPER_BUTTON_SIZE_DP.dp,
            sliderHeight = LAYOUT_SLIDER_HEIGHT_DP.dp,
            valueColor = if (lineActive) chrome.accent else chrome.inkMuted,
            valueFontWeight = if (lineActive) FontWeight.SemiBold else FontWeight.Normal,
            modifier = spotlightRowModifier(LayoutDragMetric.LINE_HEIGHT),
        )
        val paraActive = activeLayoutDragMetric == LayoutDragMetric.PARAGRAPH_SPACING
        CompactStepperSliderRow(
            label = paraLabel,
            valueText = "${"%.2f".format(draftParagraphSpacing)}em",
            value = draftParagraphSpacing,
            valueRange = paraRange,
            defaultValue = ReaderSettings.DEFAULT_PARAGRAPH_SPACING,
            step = LAYOUT_PARAGRAPH_STEP,
            onValueChange = { next ->
                draftParagraphSpacing = next
                onUpdateSettings { it.copy(paragraphSpacingEm = next).withPublisherStylesForBook(bookId, bookFormat, false) }
                if (draggingMetric == LayoutDragMetric.PARAGRAPH_SPACING) {
                    onLayoutDragChange(buildDragState(LayoutDragMetric.PARAGRAPH_SPACING, next))
                }
            },
            onDragStateChange = { dragging ->
                draggingMetric = if (dragging) LayoutDragMetric.PARAGRAPH_SPACING else null
                onLayoutDragChange(if (dragging) buildDragState(LayoutDragMetric.PARAGRAPH_SPACING, draftParagraphSpacing) else null)
            },
            onValueChangeFinished = {
                val committed = draftParagraphSpacing
                onUpdateSettings { it.copy(paragraphSpacingEm = committed).withPublisherStylesForBook(bookId, bookFormat, false) }
            },
            onStepCommit = { next ->
                draftParagraphSpacing = next
                onUpdateSettings { it.copy(paragraphSpacingEm = next).withPublisherStylesForBook(bookId, bookFormat, false) }
            },
            chrome = chrome,
            labelWidth = sliderLabelWidth,
            valueWidth = sliderValueWidth,
            buttonSize = LAYOUT_STEPPER_BUTTON_SIZE_DP.dp,
            sliderHeight = LAYOUT_SLIDER_HEIGHT_DP.dp,
            valueColor = if (paraActive) chrome.accent else chrome.inkMuted,
            valueFontWeight = if (paraActive) FontWeight.SemiBold else FontWeight.Normal,
            modifier = spotlightRowModifier(LayoutDragMetric.PARAGRAPH_SPACING),
        )
        val letterActive = activeLayoutDragMetric == LayoutDragMetric.LETTER_SPACING
        CompactStepperSliderRow(
            label = letterLabel,
            valueText = "${"%.2f".format(draftLetterSpacing)}em",
            value = draftLetterSpacing,
            valueRange = letterRange,
            defaultValue = 0f,
            step = LAYOUT_LETTER_SPACING_STEP,
            bipolarOrigin = 0f,
            onValueChange = { next ->
                draftLetterSpacing = next
                onUpdateSettings { it.copy(letterSpacingEm = next).withPublisherStylesForBook(bookId, bookFormat, false) }
                if (draggingMetric == LayoutDragMetric.LETTER_SPACING) {
                    onLayoutDragChange(buildDragState(LayoutDragMetric.LETTER_SPACING, next))
                }
            },
            onDragStateChange = { dragging ->
                draggingMetric = if (dragging) LayoutDragMetric.LETTER_SPACING else null
                onLayoutDragChange(if (dragging) buildDragState(LayoutDragMetric.LETTER_SPACING, draftLetterSpacing) else null)
            },
            onValueChangeFinished = {
                val committed = draftLetterSpacing
                onUpdateSettings { it.copy(letterSpacingEm = committed).withPublisherStylesForBook(bookId, bookFormat, false) }
            },
            onStepCommit = { next ->
                draftLetterSpacing = next
                onUpdateSettings { it.copy(letterSpacingEm = next).withPublisherStylesForBook(bookId, bookFormat, false) }
            },
            chrome = chrome,
            labelWidth = sliderLabelWidth,
            valueWidth = sliderValueWidth,
            buttonSize = LAYOUT_STEPPER_BUTTON_SIZE_DP.dp,
            sliderHeight = LAYOUT_SLIDER_HEIGHT_DP.dp,
            valueColor = if (letterActive) chrome.accent else chrome.inkMuted,
            valueFontWeight = if (letterActive) FontWeight.SemiBold else FontWeight.Normal,
            modifier = spotlightRowModifier(LayoutDragMetric.LETTER_SPACING),
        )
    }

    QuietGroupCard(
        chrome = chrome,
        containerAlpha = hudGhostAlpha,
        border = cardBorder,
        horizontalPadding = 12.dp,
        verticalPadding = 8.dp,
        itemSpacing = 4.dp,
    ) {
        val hMarginActive = activeLayoutDragMetric == LayoutDragMetric.HORIZONTAL_MARGIN
        CompactStepperSliderRow(
            label = hMarginLabel,
            valueText = "${draftHMargin.roundToInt()}dp",
            value = draftHMargin,
            valueRange = marginRange,
            defaultValue = ReaderSettings.DEFAULT_HORIZONTAL_MARGIN_DP.toFloat(),
            step = LAYOUT_MARGIN_STEP,
            onValueChange = { next ->
                val prevDp = draftHMargin.roundToInt()
                draftHMargin = next
                val nextDp = next.roundToInt()
                if (nextDp != prevDp) {
                    onUpdateSettings { it.copy(horizontalMarginDp = nextDp) }
                }
                if (draggingMetric == LayoutDragMetric.HORIZONTAL_MARGIN) {
                    onLayoutDragChange(buildDragState(LayoutDragMetric.HORIZONTAL_MARGIN, next))
                }
            },
            onDragStateChange = { dragging ->
                draggingMetric = if (dragging) LayoutDragMetric.HORIZONTAL_MARGIN else null
                onLayoutDragChange(if (dragging) buildDragState(LayoutDragMetric.HORIZONTAL_MARGIN, draftHMargin) else null)
            },
            onValueChangeFinished = {
                val committed = draftHMargin.roundToInt()
                onUpdateSettings { it.copy(horizontalMarginDp = committed) }
            },
            onStepCommit = { next ->
                val nextDp = next.roundToInt()
                draftHMargin = nextDp.toFloat()
                onUpdateSettings { it.copy(horizontalMarginDp = nextDp) }
            },
            chrome = chrome,
            labelWidth = sliderLabelWidth,
            valueWidth = sliderValueWidth,
            buttonSize = LAYOUT_STEPPER_BUTTON_SIZE_DP.dp,
            sliderHeight = LAYOUT_SLIDER_HEIGHT_DP.dp,
            valueColor = if (hMarginActive) chrome.accent else chrome.inkMuted,
            valueFontWeight = if (hMarginActive) FontWeight.SemiBold else FontWeight.Normal,
            modifier = spotlightRowModifier(LayoutDragMetric.HORIZONTAL_MARGIN),
        )
        val vMarginActive = activeLayoutDragMetric == LayoutDragMetric.VERTICAL_MARGIN
        CompactStepperSliderRow(
            label = vMarginLabel,
            valueText = "${draftVMargin.roundToInt()}dp",
            value = draftVMargin,
            valueRange = marginRange,
            defaultValue = ReaderSettings.DEFAULT_VERTICAL_MARGIN_DP.toFloat(),
            step = LAYOUT_MARGIN_STEP,
            onValueChange = { next ->
                val prevDp = draftVMargin.roundToInt()
                draftVMargin = next
                val nextDp = next.roundToInt()
                if (nextDp != prevDp) {
                    onUpdateSettings { it.copy(verticalMarginDp = nextDp) }
                }
                if (draggingMetric == LayoutDragMetric.VERTICAL_MARGIN) {
                    onLayoutDragChange(buildDragState(LayoutDragMetric.VERTICAL_MARGIN, next))
                }
            },
            onDragStateChange = { dragging ->
                draggingMetric = if (dragging) LayoutDragMetric.VERTICAL_MARGIN else null
                onLayoutDragChange(if (dragging) buildDragState(LayoutDragMetric.VERTICAL_MARGIN, draftVMargin) else null)
            },
            onValueChangeFinished = {
                val committed = draftVMargin.roundToInt()
                onUpdateSettings { it.copy(verticalMarginDp = committed) }
            },
            onStepCommit = { next ->
                val nextDp = next.roundToInt()
                draftVMargin = nextDp.toFloat()
                onUpdateSettings { it.copy(verticalMarginDp = nextDp) }
            },
            chrome = chrome,
            labelWidth = sliderLabelWidth,
            valueWidth = sliderValueWidth,
            buttonSize = LAYOUT_STEPPER_BUTTON_SIZE_DP.dp,
            sliderHeight = LAYOUT_SLIDER_HEIGHT_DP.dp,
            valueColor = if (vMarginActive) chrome.accent else chrome.inkMuted,
            valueFontWeight = if (vMarginActive) FontWeight.SemiBold else FontWeight.Normal,
            modifier = spotlightRowModifier(LayoutDragMetric.VERTICAL_MARGIN),
        )
    }

    val alignTitle = stringResource(UiR.string.reader_align_short)
    val colsTitle = stringResource(UiR.string.reader_cols_short)
    val hyphenTitle = stringResource(UiR.string.reader_hyphen_short)
    val segmentLabelWidth = rememberMaxTextWidthDp(listOf(alignTitle, colsTitle), compactLabelStyle)

    QuietGroupCard(
        chrome = chrome,
        modifier = Modifier.graphicsLayer { alpha = hudGhostAlpha },
        border = cardBorder,
        horizontalPadding = 12.dp,
        verticalPadding = 8.dp,
        itemSpacing = 8.dp,
    ) {
        val alignments = TextAlignment.entries
        val alignLabels =
            listOf(
                stringResource(UiR.string.reader_align_left),
                stringResource(UiR.string.reader_align_justify),
                stringResource(UiR.string.reader_align_center),
                stringResource(UiR.string.reader_align_right),
            )
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                text = alignTitle,
                style = compactLabelStyle,
                color = chrome.ink,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.width(segmentLabelWidth),
            )
            QuietSegmentedControl(
                items = alignLabels,
                selectedIndex = alignments.indexOf(settings.textAlignment).coerceAtLeast(0),
                onSelect = { idx ->
                    onUpdateSettings { it.copy(textAlignment = alignments[idx]).withPublisherStylesForBook(bookId, bookFormat, false) }
                },
                chrome = chrome,
                fillWidth = true,
                verticalPadding = 6.dp,
                modifier = Modifier.weight(1f),
            )
        }
        val columnModes = listOf(ColumnMode.AUTO, ColumnMode.ONE_COLUMN, ColumnMode.TWO_COLUMNS)
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                text = colsTitle,
                style = compactLabelStyle,
                color = chrome.ink,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.width(segmentLabelWidth),
            )
            QuietSegmentedControl(
                items =
                    listOf(
                        stringResource(UiR.string.label_auto),
                        stringResource(UiR.string.reader_col_1),
                        stringResource(UiR.string.reader_col_2),
                    ),
                selectedIndex = columnModes.indexOf(settings.columnMode).coerceAtLeast(0),
                onSelect = { idx -> onUpdateSettings { it.copy(columnMode = columnModes[idx]) } },
                chrome = chrome,
                fillWidth = true,
                verticalPadding = 6.dp,
                modifier = Modifier.weight(1f),
            )
            Box(
                modifier =
                    Modifier
                        .width(1.dp)
                        .height(20.dp)
                        .background(chrome.borderSubtle),
            )
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier =
                    Modifier
                        .clip(RoundedCornerShape(10.dp))
                        .clickable {
                            onUpdateSettings {
                                it.copy(hyphenation = !it.hyphenation).withPublisherStylesForBook(bookId, bookFormat, false)
                            }
                        }.padding(vertical = 2.dp),
            ) {
                Text(
                    text = hyphenTitle,
                    style = compactLabelStyle,
                    color = chrome.ink,
                    maxLines = 1,
                )
                QuietSoftSwitch(
                    checked = settings.hyphenation,
                    onCheckedChange = { enabled ->
                        onUpdateSettings {
                            it.copy(hyphenation = enabled).withPublisherStylesForBook(bookId, bookFormat, false)
                        }
                    },
                    chrome = chrome,
                )
            }
        }
        Row(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .clickable {
                        onUpdateSettings { it.copy(wrapCodeBlocks = !it.wrapCodeBlocks) }
                    }.padding(vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = stringResource(UiR.string.reader_wrap_code_blocks),
                style = compactLabelStyle,
                color = chrome.ink,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f).padding(end = 8.dp),
            )
            QuietSoftSwitch(
                checked = settings.wrapCodeBlocks,
                onCheckedChange = { enabled ->
                    onUpdateSettings { it.copy(wrapCodeBlocks = enabled) }
                },
                chrome = chrome,
            )
        }
    }
    if (bookId.isNullOrBlank()) {
        QuietGroupCard(
            chrome = chrome,
            modifier = Modifier.graphicsLayer { alpha = hudGhostAlpha },
            border = cardBorder,
            horizontalPadding = 12.dp,
            verticalPadding = 8.dp,
            itemSpacing = 8.dp,
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = stringResource(UiR.string.reader_publisher_style_overrides_title),
                    style = compactLabelStyle,
                    color = chrome.ink,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = stringResource(UiR.string.reader_publisher_style_overrides_sub),
                    style = MaterialTheme.typography.bodySmall,
                    color = chrome.inkMuted,
                )
            }
            Row(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .clickable {
                            onUpdateSettings { it.copy(epubPublisherStyles = !it.epubPublisherStyles) }
                        }.padding(vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = stringResource(UiR.string.reader_publisher_style_format_epub),
                    style = compactLabelStyle,
                    color = chrome.ink,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f).padding(end = 8.dp),
                )
                QuietSoftSwitch(
                    checked = settings.epubPublisherStyles,
                    onCheckedChange = { enabled ->
                        onUpdateSettings { it.copy(epubPublisherStyles = enabled) }
                    },
                    chrome = chrome,
                )
            }
            Row(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .clickable {
                            onUpdateSettings { it.copy(azw3PublisherStyles = !it.azw3PublisherStyles) }
                        }.padding(vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = stringResource(UiR.string.reader_publisher_style_format_azw3),
                    style = compactLabelStyle,
                    color = chrome.ink,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f).padding(end = 8.dp),
                )
                QuietSoftSwitch(
                    checked = settings.azw3PublisherStyles,
                    onCheckedChange = { enabled ->
                        onUpdateSettings { it.copy(azw3PublisherStyles = enabled) }
                    },
                    chrome = chrome,
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun NavigationTabContent(
    settings: ReaderSettings,
    chrome: QuietChromeTokens,
    isComicBook: Boolean = false,
    isAutoScrolling: Boolean = false,
    onToggleAutoScroll: (() -> Unit)? = null,
    keepScreenOnRemainingSeconds: Int,
    onExtendKeepScreenOn: () -> Unit,
    onSetKeepScreenOnMinutes: (Int) -> Unit = {},
    onCancelKeepScreenOn: (Boolean) -> Unit,
    onUpdateSettings: ((ReaderSettings) -> ReaderSettings) -> Unit,
    onOpenGestureStudio: () -> Unit = {},
    onOpenCustomizeControls: () -> Unit = {},
    viewportBoundsInWindow: Rect? = null,
    onGestureSectionVisibleChanged: (Boolean) -> Unit = {},
) {
    DisposableEffect(Unit) {
        onDispose { onGestureSectionVisibleChanged(false) }
    }
    QuietGroupCard(chrome = chrome) {
        if (isComicBook) {
            QuietSegmentedRow(
                title = stringResource(UiR.string.reader_comic_reading_mode),
                items = listOf(stringResource(UiR.string.reader_mode_paginated), stringResource(UiR.string.reader_mode_scroll)),
                selectedIndex = if (settings.comicReadingMode == ReadingMode.PAGINATED_HORIZONTAL) 0 else 1,
                onSelect = { idx ->
                    val mode = if (idx == 0) ReadingMode.PAGINATED_HORIZONTAL else ReadingMode.CONTINUOUS_VERTICAL
                    onUpdateSettings { it.copy(comicReadingMode = mode) }
                },
                chrome = chrome,
            )
            AnimatedVisibility(visible = settings.comicReadingMode == ReadingMode.PAGINATED_HORIZONTAL) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    QuietHairlineDivider(chrome)
                    QuietSegmentedRow(
                        title = stringResource(UiR.string.reader_comic_direction),
                        items =
                            listOf(
                                stringResource(UiR.string.comic_direction_rtl),
                                stringResource(UiR.string.comic_direction_ltr),
                            ),
                        selectedIndex = if (settings.comicReadingDirectionRtl) 0 else 1,
                        onSelect = { idx ->
                            onUpdateSettings { it.copy(comicReadingDirectionRtl = idx == 0) }
                        },
                        chrome = chrome,
                    )
                }
            }
        } else {
            QuietSegmentedRow(
                title = stringResource(UiR.string.reader_reading_mode),
                items = listOf(stringResource(UiR.string.reader_mode_paginated), stringResource(UiR.string.reader_mode_scroll)),
                selectedIndex = if (settings.readingMode == ReadingMode.PAGINATED_HORIZONTAL) 0 else 1,
                onSelect = { idx ->
                    val mode = if (idx == 0) ReadingMode.PAGINATED_HORIZONTAL else ReadingMode.CONTINUOUS_VERTICAL
                    onUpdateSettings { it.copy(readingMode = mode) }
                },
                chrome = chrome,
            )
            QuietHairlineDivider(chrome)
            val turnStyleEntries =
                listOf(
                    PageTurnStyle.PHYSICAL_CURL to stringResource(UiR.string.reader_turn_physical_curl),
                    PageTurnStyle.RIDGE_PUSH to stringResource(UiR.string.reader_turn_ridge_push),
                    PageTurnStyle.PALM_PUSH to stringResource(UiR.string.reader_turn_palm_push),
                    PageTurnStyle.BURN_THROUGH to stringResource(UiR.string.reader_turn_burn_through),
                    PageTurnStyle.FLUID_INK_WASH to stringResource(UiR.string.reader_turn_fluid_ink_wash),
                    PageTurnStyle.SAND_GARDEN to stringResource(UiR.string.reader_turn_sand_garden),
                    PageTurnStyle.TEAR_STRIP to stringResource(UiR.string.reader_turn_tear_strip),
                    PageTurnStyle.SLIDE to stringResource(UiR.string.reader_turn_slide),
                    PageTurnStyle.NONE to stringResource(UiR.string.reader_turn_none),
                )
            val effectiveTurnStyle =
                if (!settings.animatePageTurns) {
                    PageTurnStyle.NONE
                } else {
                    settings.pageTurnStyle
                }
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = stringResource(UiR.string.reader_page_turn_style),
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Medium,
                    color = chrome.ink,
                )
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    turnStyleEntries.forEach { (style, label) ->
                        QuietChoicePill(
                            label = label,
                            selected = effectiveTurnStyle == style,
                            onClick = {
                                onUpdateSettings {
                                    it.copy(
                                        pageTurnStyle = style,
                                        animatePageTurns = style != PageTurnStyle.NONE,
                                        pageTurnSoundEnabled =
                                            if (style == PageTurnStyle.TEAR_STRIP) true else it.pageTurnSoundEnabled,
                                    )
                                }
                            },
                            chrome = chrome,
                        )
                    }
                }
            }
            if (effectiveTurnStyle.isProcedural) {
                QuietHairlineDivider(chrome)
                QuietSwitchRow(
                    title = stringResource(UiR.string.reader_turn_sound),
                    checked = settings.pageTurnSoundEnabled,
                    onCheckedChange = { enabled -> onUpdateSettings { it.copy(pageTurnSoundEnabled = enabled) } },
                    chrome = chrome,
                )
                AnimatedVisibility(visible = settings.pageTurnSoundEnabled) {
                    var draftSoundVolume by remember(settings.sanitizedPageTurnSoundVolume) {
                        mutableFloatStateOf(settings.sanitizedPageTurnSoundVolume)
                    }
                    val volumeLabel = stringResource(UiR.string.reader_turn_sound_volume)
                    val volumeLabelStyle = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium)
                    val volumeValueStyle = MaterialTheme.typography.labelMedium
                    val volumeLabelWidth = rememberMaxTextWidthDp(listOf(volumeLabel), volumeLabelStyle)
                    val volumeValueWidth = rememberMaxTextWidthDp(listOf("100%"), volumeValueStyle)
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        QuietHairlineDivider(chrome)
                        CompactStepperSliderRow(
                            label = volumeLabel,
                            valueText = "${(draftSoundVolume * PERCENT_SCALE).roundToInt()}%",
                            value = draftSoundVolume,
                            valueRange = ReaderSettings.MIN_PAGE_TURN_SOUND_VOLUME..ReaderSettings.MAX_PAGE_TURN_SOUND_VOLUME,
                            defaultValue = ReaderSettings.DEFAULT_PAGE_TURN_SOUND_VOLUME,
                            step = 0.05f,
                            onValueChange = { next ->
                                draftSoundVolume =
                                    ((next * 20f).roundToInt() / 20f).coerceIn(
                                        ReaderSettings.MIN_PAGE_TURN_SOUND_VOLUME,
                                        ReaderSettings.MAX_PAGE_TURN_SOUND_VOLUME,
                                    )
                            },
                            onValueChangeFinished = {
                                val committed = draftSoundVolume
                                onUpdateSettings { it.copy(pageTurnSoundVolume = committed) }
                            },
                            onStepCommit = { next ->
                                val snapped =
                                    ((next * 20f).roundToInt() / 20f).coerceIn(
                                        ReaderSettings.MIN_PAGE_TURN_SOUND_VOLUME,
                                        ReaderSettings.MAX_PAGE_TURN_SOUND_VOLUME,
                                    )
                                draftSoundVolume = snapped
                                onUpdateSettings { it.copy(pageTurnSoundVolume = snapped) }
                            },
                            chrome = chrome,
                            labelWidth = volumeLabelWidth,
                            valueWidth = volumeValueWidth,
                        )
                    }
                }
                if (
                    effectiveTurnStyle == PageTurnStyle.PHYSICAL_CURL ||
                    effectiveTurnStyle == PageTurnStyle.RIDGE_PUSH ||
                    effectiveTurnStyle == PageTurnStyle.PALM_PUSH
                ) {
                    QuietHairlineDivider(chrome)
                    QuietSwitchRow(
                        title = stringResource(UiR.string.reader_turn_back_face_text),
                        checked = settings.pageTurnBackFaceTextEnabled,
                        onCheckedChange = { enabled -> onUpdateSettings { it.copy(pageTurnBackFaceTextEnabled = enabled) } },
                        chrome = chrome,
                    )
                }
                if (effectiveTurnStyle.interactionMode == PageTurnInteractionMode.TAP_ORIGIN ||
                    effectiveTurnStyle == PageTurnStyle.SAND_GARDEN ||
                    effectiveTurnStyle == PageTurnStyle.TEAR_STRIP
                ) {
                    QuietHairlineDivider(chrome)
                    var draftTurnSpeed by remember(settings.sanitizedPageTurnSpeedMultiplier) {
                        mutableFloatStateOf(settings.sanitizedPageTurnSpeedMultiplier)
                    }
                    val speedLabel = stringResource(UiR.string.reader_turn_animation_speed)
                    val speedLabelStyle = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium)
                    val speedValueStyle = MaterialTheme.typography.labelMedium
                    val speedLabelWidth = rememberMaxTextWidthDp(listOf(speedLabel), speedLabelStyle)
                    val speedValueWidth = rememberMaxTextWidthDp(listOf("2.50x"), speedValueStyle)
                    CompactStepperSliderRow(
                        label = speedLabel,
                        valueText = "%.2fx".format(java.util.Locale.US, draftTurnSpeed),
                        value = draftTurnSpeed,
                        valueRange = ReaderSettings.MIN_PAGE_TURN_SPEED_MULTIPLIER..ReaderSettings.MAX_PAGE_TURN_SPEED_MULTIPLIER,
                        defaultValue = ReaderSettings.DEFAULT_PAGE_TURN_SPEED_MULTIPLIER,
                        step = 0.1f,
                        onValueChange = { next ->
                            draftTurnSpeed = (next * 10f).roundToInt() / 10f
                        },
                        onValueChangeFinished = {
                            val committed = draftTurnSpeed
                            onUpdateSettings { it.copy(pageTurnSpeedMultiplier = committed) }
                        },
                        onStepCommit = { next ->
                            val snapped =
                                ((next * 10f).roundToInt() / 10f).coerceIn(
                                    ReaderSettings.MIN_PAGE_TURN_SPEED_MULTIPLIER,
                                    ReaderSettings.MAX_PAGE_TURN_SPEED_MULTIPLIER,
                                )
                            draftTurnSpeed = snapped
                            onUpdateSettings { it.copy(pageTurnSpeedMultiplier = snapped) }
                        },
                        chrome = chrome,
                        labelWidth = speedLabelWidth,
                        valueWidth = speedValueWidth,
                    )
                }
            }
        }
        QuietHairlineDivider(chrome)
        QuietSwitchRow(
            title = stringResource(UiR.string.reader_volume_turns),
            checked = settings.gestureConfig.volumeKeyAction != com.linleon.reader.model.VolumeKeyAction.SYSTEM_VOLUME,
            onCheckedChange = { enabled ->
                onUpdateSettings { current ->
                    val nextAction =
                        if (enabled) {
                            com.linleon.reader.model.VolumeKeyAction.PAGE_TURN
                        } else {
                            com.linleon.reader.model.VolumeKeyAction.SYSTEM_VOLUME
                        }
                    current.copy(
                        volumeKeyNavigation = enabled,
                        gestureConfig = current.gestureConfig.copy(volumeKeyAction = nextAction),
                    )
                }
            },
            chrome = chrome,
        )
        QuietHairlineDivider(chrome)
        QuietSwitchRow(
            title = stringResource(UiR.string.reader_remember_jump_position),
            subtitle = stringResource(UiR.string.reader_remember_jump_position_sub),
            checked = settings.rememberJumpPosition,
            onCheckedChange = { enabled ->
                onUpdateSettings { it.copy(rememberJumpPosition = enabled) }
            },
            chrome = chrome,
        )
    }

    QuietGroupCard(chrome = chrome) {
        QuietSwitchRow(
            title = stringResource(UiR.string.reader_bottom_status_bar),
            checked = settings.showFooterBar,
            onCheckedChange = { enabled -> onUpdateSettings { it.copy(showFooterBar = enabled) } },
            chrome = chrome,
        )
        if (settings.showFooterBar) {
            QuietHairlineDivider(chrome)
            FooterStatusBarBuilder(
                settings = settings,
                chrome = chrome,
                onUpdateSettings = onUpdateSettings,
            )
        }
    }

    QuietGroupCard(chrome = chrome) {
        QuietSwitchRow(
            title = stringResource(UiR.string.reader_bottom_tab_bar_short),
            subtitle = stringResource(UiR.string.reader_bottom_tab_bar_minimal),
            checked = settings.showReaderBottomTabBar,
            onCheckedChange = { enabled -> onUpdateSettings { it.copy(showReaderBottomTabBar = enabled) } },
            chrome = chrome,
        )
        QuietHairlineDivider(chrome)
        QuietSwitchRow(
            title = stringResource(UiR.string.reader_overlay_blur_title),
            subtitle = stringResource(UiR.string.reader_overlay_blur_sub),
            checked = settings.readerOverlayBlurEnabled,
            onCheckedChange = { enabled -> onUpdateSettings { it.copy(readerOverlayBlurEnabled = enabled) } },
            chrome = chrome,
        )
        QuietHairlineDivider(chrome)
        Box(
            modifier =
                Modifier.onGloballyPositioned { coords ->
                    val viewport = viewportBoundsInWindow
                    val visible =
                        if (viewport != null && coords.isAttached) {
                            val b = coords.boundsInWindow()
                            val overlap = minOf(b.bottom, viewport.bottom) - maxOf(b.top, viewport.top)
                            overlap >= (b.height * 0.4f).coerceAtLeast(16f)
                        } else {
                            false
                        }
                    onGestureSectionVisibleChanged(visible)
                },
        ) {
            ReaderSettingsNavRow(
                icon = Lucide.SlidersHorizontal,
                title = stringResource(UiR.string.settings_gestures),
                subtitle =
                    stringResource(
                        UiR.string.settings_gestures_sub,
                        settings.gestureConfig.preset.localizedLabel(),
                        settings.gestureConfig.leftEdgeDrag.localizedLabel(),
                    ),
                chrome = chrome,
                onClick = onOpenGestureStudio,
            )
        }
        QuietHairlineDivider(chrome)
        ReaderSettingsNavRow(
            icon = Lucide.LayoutGrid,
            title = stringResource(UiR.string.reader_customize_bars),
            subtitle =
                if (settings.showReaderBottomTabBar) {
                    stringResource(
                        UiR.string.settings_reader_layout_sub,
                        settings.readerTopBarItems.size,
                        settings.readerBottomBarItems.size,
                    )
                } else {
                    stringResource(UiR.string.settings_reader_layout_hidden_sub)
                },
            chrome = chrome,
            onClick = onOpenCustomizeControls,
        )
    }

    AutoScrollControlCard(
        settings = settings,
        chrome = chrome,
        isAutoScrolling = isAutoScrolling,
        onToggleAutoScroll = onToggleAutoScroll,
        onUpdateSettings = onUpdateSettings,
    )

    KeepAwakeControlCard(
        settings = settings,
        chrome = chrome,
        keepScreenOnRemainingSeconds = keepScreenOnRemainingSeconds,
        onSetKeepScreenOnMinutes = onSetKeepScreenOnMinutes,
        onCancelKeepScreenOn = onCancelKeepScreenOn,
        onUpdateSettings = onUpdateSettings,
    )
}

@Composable
private fun AutoScrollControlCard(
    settings: ReaderSettings,
    chrome: QuietChromeTokens,
    isAutoScrolling: Boolean,
    onToggleAutoScroll: (() -> Unit)?,
    onUpdateSettings: ((ReaderSettings) -> ReaderSettings) -> Unit,
) {
    var draftSpeed by remember(settings.autoScrollSpeedDpPerSec) {
        mutableFloatStateOf(settings.sanitizedAutoScrollSpeedDpPerSec)
    }
    var draftInterval by remember(settings.autoScrollPageIntervalSec) {
        mutableFloatStateOf(settings.sanitizedAutoScrollPageIntervalSec)
    }

    QuietGroupCard(chrome = chrome) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = stringResource(UiR.string.reader_auto_scroll_title),
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                color = chrome.ink,
            )
            if (onToggleAutoScroll != null) {
                Surface(
                    onClick = onToggleAutoScroll,
                    shape = CircleShape,
                    color = if (isAutoScrolling) chrome.accent else chrome.accent.copy(alpha = 0.14f),
                    contentColor = if (isAutoScrolling) chrome.surface else chrome.accent,
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Icon(
                            imageVector = if (isAutoScrolling) Lucide.Square else Lucide.Play,
                            contentDescription = null,
                            modifier = Modifier.size(13.dp),
                        )
                        Text(
                            text =
                                stringResource(
                                    if (isAutoScrolling) {
                                        UiR.string.reader_auto_scroll_stop
                                    } else {
                                        UiR.string.reader_auto_scroll_start
                                    },
                                ),
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                }
            }
        }
        QuietHairlineDivider(chrome)
        CompactStepperSliderRow(
            label = stringResource(UiR.string.reader_auto_scroll_speed),
            valueText = stringResource(UiR.string.reader_auto_scroll_speed_short, draftSpeed.roundToInt()),
            value = draftSpeed,
            valueRange =
                ReaderSettings.MIN_AUTO_SCROLL_SPEED_DP_PER_SEC..ReaderSettings.MAX_AUTO_SCROLL_SPEED_DP_PER_SEC,
            defaultValue = ReaderSettings.DEFAULT_AUTO_SCROLL_SPEED_DP_PER_SEC,
            step = 5f,
            onValueChange = { draftSpeed = it.roundToInt().toFloat() },
            onValueChangeFinished = {
                val committed = draftSpeed.roundToInt().toFloat()
                onUpdateSettings { it.copy(autoScrollSpeedDpPerSec = committed) }
            },
            onStepCommit = { next ->
                val committed = next.roundToInt().toFloat()
                draftSpeed = committed
                onUpdateSettings { it.copy(autoScrollSpeedDpPerSec = committed) }
            },
            chrome = chrome,
            labelWidth = 92.dp,
            valueWidth = 58.dp,
        )
        QuietHairlineDivider(chrome)
        CompactStepperSliderRow(
            label = stringResource(UiR.string.reader_auto_scroll_page_interval),
            valueText = stringResource(UiR.string.reader_auto_scroll_interval_short, draftInterval.roundToInt()),
            value = draftInterval,
            valueRange =
                ReaderSettings.MIN_AUTO_SCROLL_PAGE_INTERVAL_SEC..ReaderSettings.MAX_AUTO_SCROLL_PAGE_INTERVAL_SEC,
            defaultValue = ReaderSettings.DEFAULT_AUTO_SCROLL_PAGE_INTERVAL_SEC,
            step = 1f,
            onValueChange = { draftInterval = it.roundToInt().toFloat() },
            onValueChangeFinished = {
                val committed = draftInterval.roundToInt().toFloat()
                onUpdateSettings { it.copy(autoScrollPageIntervalSec = committed) }
            },
            onStepCommit = { next ->
                val committed = next.roundToInt().toFloat()
                draftInterval = committed
                onUpdateSettings { it.copy(autoScrollPageIntervalSec = committed) }
            },
            chrome = chrome,
            labelWidth = 92.dp,
            valueWidth = 58.dp,
        )
        QuietHairlineDivider(chrome)
        QuietSwitchRow(
            title = stringResource(UiR.string.reader_auto_scroll_pause_on_touch),
            subtitle = stringResource(UiR.string.reader_auto_scroll_pause_on_touch_sub),
            checked = settings.autoScrollPauseOnTouch,
            onCheckedChange = { enabled ->
                onUpdateSettings { it.copy(autoScrollPauseOnTouch = enabled) }
            },
            chrome = chrome,
        )
        QuietHairlineDivider(chrome)
        QuietSwitchRow(
            title = stringResource(UiR.string.reader_auto_scroll_keep_screen_on),
            subtitle = stringResource(UiR.string.reader_auto_scroll_keep_screen_on_sub),
            checked = settings.autoScrollKeepScreenOn,
            onCheckedChange = { enabled ->
                onUpdateSettings { it.copy(autoScrollKeepScreenOn = enabled) }
            },
            chrome = chrome,
        )
    }
}

@Composable
private fun MangaTabContent(
    settings: ReaderSettings,
    chrome: QuietChromeTokens,
    onUpdateSettings: ((ReaderSettings) -> ReaderSettings) -> Unit,
    onOpenGestureStudio: () -> Unit = {},
    viewportBoundsInWindow: Rect? = null,
    onGestureSectionVisibleChanged: (Boolean) -> Unit = {},
) {
    DisposableEffect(Unit) {
        onDispose { onGestureSectionVisibleChanged(false) }
    }
    QuietGroupCard(chrome = chrome) {
        QuietSegmentedRow(
            title = stringResource(UiR.string.reader_comic_reading_mode),
            items = listOf(stringResource(UiR.string.reader_mode_paginated), stringResource(UiR.string.reader_mode_scroll)),
            selectedIndex = if (settings.comicReadingMode == ReadingMode.PAGINATED_HORIZONTAL) 0 else 1,
            onSelect = { idx ->
                val mode = if (idx == 0) ReadingMode.PAGINATED_HORIZONTAL else ReadingMode.CONTINUOUS_VERTICAL
                onUpdateSettings { it.copy(comicReadingMode = mode) }
            },
            chrome = chrome,
        )
        AnimatedVisibility(visible = settings.comicReadingMode == ReadingMode.PAGINATED_HORIZONTAL) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                QuietHairlineDivider(chrome)
                QuietSegmentedRow(
                    title = stringResource(UiR.string.reader_comic_direction),
                    items =
                        listOf(
                            stringResource(UiR.string.comic_direction_rtl),
                            stringResource(UiR.string.comic_direction_ltr),
                        ),
                    selectedIndex = if (settings.comicReadingDirectionRtl) 0 else 1,
                    onSelect = { idx ->
                        onUpdateSettings { it.copy(comicReadingDirectionRtl = idx == 0) }
                    },
                    chrome = chrome,
                )
            }
        }
        QuietHairlineDivider(chrome)
        Text(
            text = stringResource(UiR.string.reader_manga_defaults_hint),
            style = MaterialTheme.typography.bodySmall,
            color = chrome.inkMuted,
        )
    }

    QuietGroupCard(chrome = chrome) {
        Box(
            modifier =
                Modifier.onGloballyPositioned { coords ->
                    val viewport = viewportBoundsInWindow
                    val visible =
                        if (viewport != null && coords.isAttached) {
                            val b = coords.boundsInWindow()
                            val overlap = minOf(b.bottom, viewport.bottom) - maxOf(b.top, viewport.top)
                            overlap >= (b.height * 0.4f).coerceAtLeast(16f)
                        } else {
                            false
                        }
                    onGestureSectionVisibleChanged(visible)
                },
        ) {
            ReaderSettingsNavRow(
                icon = Lucide.SlidersHorizontal,
                title = stringResource(UiR.string.settings_gestures),
                subtitle =
                    stringResource(
                        UiR.string.settings_gestures_sub,
                        settings.gestureConfig.preset.localizedLabel(),
                        settings.gestureConfig.leftEdgeDrag.localizedLabel(),
                    ),
                chrome = chrome,
                onClick = onOpenGestureStudio,
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun KeepAwakeControlCard(
    settings: ReaderSettings,
    chrome: QuietChromeTokens,
    keepScreenOnRemainingSeconds: Int,
    onSetKeepScreenOnMinutes: (Int) -> Unit,
    onCancelKeepScreenOn: (Boolean) -> Unit,
    onUpdateSettings: ((ReaderSettings) -> ReaderSettings) -> Unit,
) {
    var showCustomDialog by remember { mutableStateOf(false) }
    var lastCustomMinutes by remember { mutableStateOf(DEFAULT_CUSTOM_KEEP_AWAKE_MINUTES) }

    val isAlways = settings.keepScreenOnWhileReading
    val isCustomTimer = !isAlways && keepScreenOnRemainingSeconds > 0
    val activeMinutes = ((keepScreenOnRemainingSeconds + 59) / 60).coerceAtLeast(1)
    val selectedIndex =
        when {
            isAlways -> 2
            isCustomTimer -> 1
            else -> 0
        }
    val customSegmentLabel =
        if (isCustomTimer) {
            stringResource(UiR.string.reader_keep_awake_minutes_short, activeMinutes)
        } else {
            stringResource(UiR.string.reader_keep_awake_custom)
        }

    QuietGroupCard(chrome = chrome) {
        QuietSegmentedRow(
            title = stringResource(UiR.string.reader_keep_awake_title),
            items =
                listOf(
                    stringResource(UiR.string.reader_keep_awake_sys),
                    customSegmentLabel,
                    stringResource(UiR.string.reader_keep_awake_always),
                ),
            selectedIndex = selectedIndex,
            onSelect = { idx ->
                when (idx) {
                    0 -> {
                        onUpdateSettings { it.copy(keepScreenOnWhileReading = false, keepScreenOnMinutes = 0) }
                        onCancelKeepScreenOn(false)
                    }
                    1 -> {
                        if (isCustomTimer) {
                            lastCustomMinutes = activeMinutes
                        }
                        showCustomDialog = true
                    }
                    2 -> {
                        if (keepScreenOnRemainingSeconds > 0) {
                            onCancelKeepScreenOn(true)
                        }
                        onUpdateSettings { it.copy(keepScreenOnWhileReading = true) }
                    }
                }
            },
            chrome = chrome,
        )
        Text(
            text =
                when {
                    isAlways -> stringResource(UiR.string.reader_keep_awake_always_desc)
                    isCustomTimer ->
                        stringResource(
                            UiR.string.reader_screen_awake_remaining,
                            formatCountdown(keepScreenOnRemainingSeconds),
                        )
                    else -> stringResource(UiR.string.reader_screen_timeout_system)
                },
            style = MaterialTheme.typography.bodySmall,
            color = if (isCustomTimer || isAlways) chrome.accent else chrome.inkMuted,
        )
        AnimatedVisibility(visible = isCustomTimer) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                val buttonBg = chrome.ink.copy(alpha = if (chrome.isDark) 0.10f else 0.06f)
                CompactStepperButton(
                    icon = Lucide.Minus,
                    contentDescription = stringResource(UiR.string.tts_decrease_cd, stringResource(UiR.string.reader_keep_awake_title)),
                    enabled = activeMinutes > 1,
                    buttonBg = buttonBg,
                    chrome = chrome,
                    onClick = {
                        val next = (activeMinutes - KEEP_AWAKE_QUICK_STEP_MINUTES).coerceAtLeast(1)
                        lastCustomMinutes = next
                        onSetKeepScreenOnMinutes(next)
                    },
                )
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = chrome.card,
                    border = BorderStroke(1.dp, chrome.border),
                    modifier =
                        Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(10.dp))
                            .clickable {
                                lastCustomMinutes = activeMinutes
                                showCustomDialog = true
                            },
                ) {
                    Text(
                        text = stringResource(UiR.string.reader_keep_awake_edit_minutes, activeMinutes),
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Medium,
                        color = chrome.ink,
                        textAlign = TextAlign.Center,
                        maxLines = 1,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
                    )
                }
                CompactStepperButton(
                    icon = Lucide.Plus,
                    contentDescription = stringResource(UiR.string.tts_increase_cd, stringResource(UiR.string.reader_keep_awake_title)),
                    enabled = activeMinutes < MAX_CUSTOM_KEEP_AWAKE_MINUTES,
                    buttonBg = buttonBg,
                    chrome = chrome,
                    onClick = {
                        val next = (activeMinutes + KEEP_AWAKE_QUICK_STEP_MINUTES).coerceAtMost(MAX_CUSTOM_KEEP_AWAKE_MINUTES)
                        lastCustomMinutes = next
                        onSetKeepScreenOnMinutes(next)
                    },
                )
            }
        }
    }

    if (showCustomDialog) {
        CustomKeepAwakeMinutesDialog(
            initialMinutes = if (isCustomTimer) activeMinutes else lastCustomMinutes,
            chrome = chrome,
            onDismiss = { showCustomDialog = false },
            onConfirm = { minutes ->
                lastCustomMinutes = minutes
                showCustomDialog = false
                onUpdateSettings { it.copy(keepScreenOnWhileReading = false) }
                onSetKeepScreenOnMinutes(minutes)
            },
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CustomKeepAwakeMinutesDialog(
    initialMinutes: Int,
    chrome: QuietChromeTokens,
    onDismiss: () -> Unit,
    onConfirm: (Int) -> Unit,
) {
    var minutesText by remember(initialMinutes) { mutableStateOf(initialMinutes.toString()) }
    val parsedMinutes = minutesText.trim().toIntOrNull()
    val isValid = parsedMinutes != null && parsedMinutes in 1..MAX_CUSTOM_KEEP_AWAKE_MINUTES
    val buttonBg = chrome.ink.copy(alpha = if (chrome.isDark) 0.10f else 0.06f)

    QuietAlertDialog(
        onDismissRequest = onDismiss,
        chrome = chrome,
        title = {
            Text(stringResource(UiR.string.reader_keep_awake_custom_dialog_title), color = chrome.ink)
        },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(
                    text = stringResource(UiR.string.reader_keep_awake_custom_dialog_hint, MAX_CUSTOM_KEEP_AWAKE_MINUTES),
                    style = MaterialTheme.typography.bodySmall,
                    color = chrome.inkMuted,
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    CompactStepperButton(
                        icon = Lucide.Minus,
                        contentDescription = stringResource(UiR.string.tts_decrease_cd, stringResource(UiR.string.reader_keep_awake_title)),
                        enabled = (parsedMinutes ?: 1) > 1,
                        buttonBg = buttonBg,
                        chrome = chrome,
                        onClick = {
                            val cur = (parsedMinutes ?: initialMinutes).coerceIn(1, MAX_CUSTOM_KEEP_AWAKE_MINUTES)
                            minutesText = (cur - 1).coerceAtLeast(1).toString()
                        },
                    )
                    QuietTextInput(
                        value = minutesText,
                        onValueChange = { raw ->
                            val digitsOnly = raw.filter { it.isDigit() }.take(3)
                            minutesText = digitsOnly
                        },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        chrome = chrome,
                        trailingContent = {
                            Text(
                                text = stringResource(UiR.string.reader_keep_awake_min_unit),
                                color = chrome.inkMuted,
                                style = MaterialTheme.typography.bodySmall,
                            )
                        },
                        modifier = Modifier.weight(1f),
                    )
                    CompactStepperButton(
                        icon = Lucide.Plus,
                        contentDescription = stringResource(UiR.string.tts_increase_cd, stringResource(UiR.string.reader_keep_awake_title)),
                        enabled = (parsedMinutes ?: 0) < MAX_CUSTOM_KEEP_AWAKE_MINUTES,
                        buttonBg = buttonBg,
                        chrome = chrome,
                        onClick = {
                            val cur = (parsedMinutes ?: 0).coerceIn(0, MAX_CUSTOM_KEEP_AWAKE_MINUTES)
                            minutesText = (cur + 1).coerceAtMost(MAX_CUSTOM_KEEP_AWAKE_MINUTES).toString()
                        },
                    )
                }
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    CUSTOM_KEEP_AWAKE_PRESETS.forEach { preset ->
                        val selected = parsedMinutes == preset
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = if (selected) chrome.accentSoft else chrome.card,
                            border = BorderStroke(1.dp, if (selected) chrome.accent else chrome.borderSubtle),
                            modifier =
                                Modifier
                                    .clip(RoundedCornerShape(10.dp))
                                    .clickable { minutesText = preset.toString() },
                        ) {
                            Text(
                                text = stringResource(UiR.string.reader_keep_awake_minutes_short, preset),
                                style = MaterialTheme.typography.labelMedium,
                                color = if (selected) chrome.accent else chrome.ink,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = isValid,
                onClick = { parsedMinutes?.let(onConfirm) },
            ) {
                Text(
                    text = stringResource(UiR.string.action_apply),
                    color = if (isValid) chrome.accent else chrome.inkMuted,
                )
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(UiR.string.action_cancel), color = chrome.inkMuted)
            }
        },
    )
}

@Composable
private fun ReaderSettingsNavRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    chrome: QuietChromeTokens,
    onClick: () -> Unit,
) {
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .quietCardRowHighlight(
                    chrome = chrome,
                    onClick = onClick,
                ).padding(vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier =
                Modifier
                    .size(34.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(chrome.card),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                modifier = Modifier.size(17.dp),
                tint = chrome.accent,
            )
        }
        Column(modifier = Modifier.weight(1f).padding(horizontal = 12.dp)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium,
                color = chrome.ink,
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = chrome.inkMuted,
            )
        }
        Icon(
            imageVector = Lucide.ChevronRight,
            contentDescription = null,
            modifier = Modifier.size(18.dp),
            tint = chrome.inkMuted,
        )
    }
}

@Composable
private fun QuietSliderLabelRow(
    label: String,
    valueText: String,
    chrome: QuietChromeTokens,
    leadingIcon: (@Composable () -> Unit)? = null,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (leadingIcon != null) {
                leadingIcon()
            }
            Text(text = label, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium, color = chrome.ink)
        }
        Text(text = valueText, style = MaterialTheme.typography.labelMedium, color = chrome.inkMuted)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun FooterStatusBarBuilder(
    settings: ReaderSettings,
    chrome: QuietChromeTokens,
    onUpdateSettings: ((ReaderSettings) -> ReaderSettings) -> Unit,
) {
    data class FooterSlot(
        val key: String,
        val label: String,
        val active: Boolean,
        val onToggle: (Boolean) -> Unit,
    )

    val slots =
        listOf(
            FooterSlot("chapter", stringResource(UiR.string.reader_footer_chapter), settings.showFooterChapter) { v ->
                onUpdateSettings { it.copy(showFooterChapter = v) }
            },
            FooterSlot("progress", stringResource(UiR.string.reader_footer_progress), settings.showFooterProgress) { v ->
                onUpdateSettings {
                    it.copy(
                        showFooterProgress = v,
                        showFooterChapterProgress = if (v) false else it.showFooterChapterProgress,
                    )
                }
            },
            FooterSlot(
                "chapter_progress",
                stringResource(UiR.string.reader_footer_chapter_progress),
                settings.showFooterChapterProgress,
            ) { v ->
                onUpdateSettings {
                    it.copy(
                        showFooterChapterProgress = v,
                        showFooterProgress = if (v) false else it.showFooterProgress,
                    )
                }
            },
            FooterSlot("page", stringResource(UiR.string.reader_footer_page), settings.showFooterPageNumber) { v ->
                onUpdateSettings {
                    it.copy(
                        showFooterPageNumber = v,
                        showFooterChapterPageNumber = if (v) false else it.showFooterChapterPageNumber,
                    )
                }
            },
            FooterSlot(
                "chapter_page",
                stringResource(UiR.string.reader_footer_chapter_page),
                settings.showFooterChapterPageNumber,
            ) { v ->
                onUpdateSettings {
                    it.copy(
                        showFooterChapterPageNumber = v,
                        showFooterPageNumber = if (v) false else it.showFooterPageNumber,
                    )
                }
            },
            FooterSlot("progress_bar", stringResource(UiR.string.reader_footer_bar), settings.showFooterProgressBar) { v ->
                onUpdateSettings {
                    it.copy(
                        showFooterProgressBar = v,
                        showFooterChapterProgressBar = if (v) false else it.showFooterChapterProgressBar,
                    )
                }
            },
            FooterSlot(
                "chapter_progress_bar",
                stringResource(UiR.string.reader_footer_chapter_bar),
                settings.showFooterChapterProgressBar,
            ) { v ->
                onUpdateSettings {
                    it.copy(
                        showFooterChapterProgressBar = v,
                        showFooterProgressBar = if (v) false else it.showFooterProgressBar,
                    )
                }
            },
            FooterSlot("separator", stringResource(UiR.string.reader_footer_divider), settings.showFooterSeparator) { v ->
                onUpdateSettings { it.copy(showFooterSeparator = v) }
            },
            FooterSlot("battery", stringResource(UiR.string.reader_footer_battery), settings.showFooterBattery) { v ->
                onUpdateSettings { it.copy(showFooterBattery = v) }
            },
            FooterSlot("time_h", stringResource(UiR.string.reader_footer_hour), settings.footerTimeFormat == FooterTimeFormat.HOUR) { v ->
                onUpdateSettings { it.copy(footerTimeFormat = if (v) FooterTimeFormat.HOUR else FooterTimeFormat.OFF) }
            },
            FooterSlot(
                "time_hm",
                stringResource(UiR.string.reader_footer_hour_min),
                settings.footerTimeFormat == FooterTimeFormat.HOUR_MINUTE,
            ) { v ->
                onUpdateSettings {
                    it.copy(footerTimeFormat = if (v) FooterTimeFormat.HOUR_MINUTE else FooterTimeFormat.OFF)
                }
            },
        )
    val batteryPreview = rememberBatteryPercent(settings.showFooterBattery) ?: 84
    val clockHourPreview = rememberFormattedClock(FooterTimeFormat.HOUR).ifBlank { "15" }
    val clockHourMinPreview = rememberFormattedClock(FooterTimeFormat.HOUR_MINUTE).ifBlank { "15:54" }
    val activeSlots = slots.filter { it.active }
    val traySlots = slots.filterNot { it.active }
    val hasRightMetrics =
        settings.showFooterPageNumber ||
        settings.showFooterChapterPageNumber ||
            settings.showFooterProgress ||
            settings.showFooterChapterProgress ||
            settings.showFooterBattery ||
            settings.footerTimeFormat != FooterTimeFormat.OFF

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            text = stringResource(UiR.string.reader_footer_preview_hint),
            style = MaterialTheme.typography.bodySmall,
            color = chrome.inkMuted,
        )
        // Mini realistic reader page showing the actual final bottom status bar result.
        Surface(
            shape = RoundedCornerShape(14.dp),
            color = chrome.bg,
            border = BorderStroke(1.dp, chrome.border),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                // Subtle mock prose lines to frame the bottom status bar in context
                Box(
                    modifier =
                        Modifier
                            .fillMaxWidth(0.88f)
                            .height(5.dp)
                            .clip(RoundedCornerShape(999.dp))
                            .background(chrome.borderSubtle),
                )
                Box(
                    modifier =
                        Modifier
                            .fillMaxWidth(0.62f)
                            .height(5.dp)
                            .clip(RoundedCornerShape(999.dp))
                            .background(chrome.borderSubtle),
                )
                Spacer(Modifier.height(4.dp))

                // Real divider line (clickable + wiggling)
                if (settings.showFooterSeparator) {
                    val divJiggle = rememberJiggleRotation(seed = 101, active = true, amplitudeDeg = 0.5f)
                    Box(
                        modifier =
                            Modifier
                                .fillMaxWidth()
                                .graphicsLayer { rotationZ = divJiggle }
                                .clickable { onUpdateSettings { it.copy(showFooterSeparator = false) } }
                                .padding(vertical = 4.dp),
                    ) {
                        Box(
                            modifier =
                                Modifier
                                    .fillMaxWidth()
                                    .height(1.dp)
                                    .background(chrome.ink.copy(alpha = 0.25f)),
                        )
                    }
                }

                // Real progress bar track + fill (clickable + wiggling)
                if (settings.showFooterProgressBar || settings.showFooterChapterProgressBar) {
                    val barJiggle = rememberJiggleRotation(seed = 202, active = true, amplitudeDeg = 0.6f)
                    val previewBarFraction = if (settings.showFooterChapterProgressBar) 0.64f else 0.39f
                    Box(
                        modifier =
                            Modifier
                                .fillMaxWidth()
                                .graphicsLayer { rotationZ = barJiggle }
                                .clickable {
                                    onUpdateSettings {
                                        it.copy(
                                            showFooterProgressBar = false,
                                            showFooterChapterProgressBar = false,
                                        )
                                    }
                                }.padding(vertical = 3.dp),
                    ) {
                        Box(
                            modifier =
                                Modifier
                                    .fillMaxWidth()
                                    .height(3.dp)
                                    .clip(RoundedCornerShape(999.dp))
                                    .background(chrome.ink.copy(alpha = 0.14f)),
                        ) {
                            Box(
                                modifier =
                                    Modifier
                                        .fillMaxWidth(previewBarFraction)
                                        .height(3.dp)
                                        .clip(RoundedCornerShape(999.dp))
                                        .background(chrome.accent.copy(alpha = 0.75f)),
                            )
                        }
                    }
                }

                // Real bottom text row (chapter left, metrics right — each part wiggles and taps out)
                if (settings.showFooterChapter || hasRightMetrics) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (settings.showFooterChapter) {
                            val chJiggle = rememberJiggleRotation(seed = 303, active = true, amplitudeDeg = 1.0f)
                            Text(
                                text = stringResource(UiR.string.reader_footer_sample_chapter),
                                style = MaterialTheme.typography.labelSmall,
                                color = chrome.ink.copy(alpha = 0.68f),
                                maxLines = 1,
                                modifier =
                                    Modifier
                                        .weight(1f, fill = false)
                                        .graphicsLayer { rotationZ = chJiggle }
                                        .clickable { onUpdateSettings { it.copy(showFooterChapter = false) } }
                                        .padding(vertical = 2.dp, horizontal = 2.dp),
                            )
                        } else {
                            Spacer(Modifier.width(4.dp))
                        }
                        if (hasRightMetrics) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                var renderedAny = false
                                if (settings.showFooterBattery) {
                                    renderedAny = true
                                    val jiggle = rememberJiggleRotation(seed = 606, active = true, amplitudeDeg = 1.6f)
                                    Box(
                                        modifier =
                                            Modifier
                                                .graphicsLayer { rotationZ = jiggle }
                                                .clickable { onUpdateSettings { it.copy(showFooterBattery = false) } }
                                                .padding(vertical = 2.dp, horizontal = 2.dp),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        BatteryLevelIcon(
                                            percent = batteryPreview,
                                            tint = chrome.ink.copy(alpha = 0.72f),
                                        )
                                    }
                                }
                                val textParts =
                                    buildList {
                                        if (settings.showFooterPageNumber) {
                                            add(Triple(404, "124/318") { onUpdateSettings { it.copy(showFooterPageNumber = false) } })
                                        }
                                        if (settings.showFooterProgress) {
                                            add(Triple(505, "39.0%") { onUpdateSettings { it.copy(showFooterProgress = false) } })
                                        } else if (settings.showFooterChapterProgress) {
                                            add(Triple(506, "64.0%") { onUpdateSettings { it.copy(showFooterChapterProgress = false) } })
                                        }
                                        when (settings.footerTimeFormat) {
                                            FooterTimeFormat.HOUR ->
                                                add(
                                                    Triple(707, clockHourPreview) {
                                                        onUpdateSettings { it.copy(footerTimeFormat = FooterTimeFormat.OFF) }
                                                    },
                                                )
                                            FooterTimeFormat.HOUR_MINUTE ->
                                                add(
                                                    Triple(808, clockHourMinPreview) {
                                                        onUpdateSettings { it.copy(footerTimeFormat = FooterTimeFormat.OFF) }
                                                    },
                                                )
                                            FooterTimeFormat.OFF -> Unit
                                        }
                                    }
                                textParts.forEachIndexed { idx, (seed, text, onRemove) ->
                                    if (renderedAny || idx > 0) {
                                        Text(
                                            text = "·",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = chrome.inkMuted,
                                        )
                                    }
                                    val jiggle = rememberJiggleRotation(seed = seed, active = true, amplitudeDeg = 1.6f)
                                    Text(
                                        text = text,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = chrome.ink.copy(alpha = 0.72f),
                                        modifier =
                                            Modifier
                                                .graphicsLayer { rotationZ = jiggle }
                                                .clickable(onClick = onRemove)
                                                .padding(vertical = 2.dp, horizontal = 2.dp),
                                    )
                                }
                            }
                        }
                    }
                } else if (activeSlots.isEmpty()) {
                    Text(
                        text = stringResource(UiR.string.reader_footer_empty_hint),
                        style = MaterialTheme.typography.bodySmall,
                        color = chrome.inkMuted,
                    )
                }
            }
        }
        if (traySlots.isNotEmpty()) {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                for (slot in traySlots) {
                    FooterSlotChip(
                        label = "+ ${slot.label}",
                        inBar = false,
                        chrome = chrome,
                        onClick = { slot.onToggle(true) },
                    )
                }
            }
        }
    }
}

@Composable
private fun FooterSlotChip(
    label: String,
    inBar: Boolean,
    chrome: QuietChromeTokens,
    onClick: () -> Unit,
) {
    val bg = if (inBar) chrome.accentSoft else chrome.card
    val borderColor = if (inBar) chrome.accent else chrome.borderSubtle
    val textColor = if (inBar) chrome.accent else chrome.ink
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = bg,
        border = BorderStroke(1.dp, borderColor),
        modifier = Modifier.clickable(onClick = onClick),
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = textColor,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
        )
    }
}

@Composable
private fun ManageFontsDialog(
    allFonts: List<AvailableFontFamily>,
    settings: ReaderSettings,
    chrome: QuietChromeTokens,
    onDismiss: () -> Unit,
    onToggleCurated: (String) -> Unit,
    onSelectFont: (AvailableFontFamily) -> Unit,
    onImportFont: () -> Unit,
) {
    var query by remember { mutableStateOf("") }
    val filtered = remember(allFonts, query) { SystemFontCatalog.filterFonts(allFonts, query) }
    val curatedLower =
        remember(settings.curatedFontFamilies) {
            settings.curatedFontFamilies.map { it.lowercase() }.toSet()
        }

    QuietAlertDialog(
        onDismissRequest = onDismiss,
        chrome = chrome,
        title = {
            Text(stringResource(UiR.string.reader_manage_fonts), color = chrome.ink)
        },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                QuietSearchBox(
                    value = query,
                    onValueChange = { query = it },
                    placeholder = stringResource(UiR.string.reader_search_fonts_placeholder),
                    chrome = chrome,
                    modifier = Modifier.fillMaxWidth(),
                )
                Text(
                    text = stringResource(UiR.string.reader_manage_fonts_hint),
                    style = MaterialTheme.typography.labelSmall,
                    color = chrome.inkMuted,
                )
                LazyColumn(
                    modifier = Modifier.fillMaxWidth().height(300.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    items(filtered, key = { it.id }) { font ->
                        val isCurated = font.isCustom || font.displayName.lowercase() in curatedLower
                        val isSelected =
                            if (font.isCustom) {
                                settings.customFontId == font.customFontId
                            } else {
                                settings.customFontId == null && settings.fontFamily.equals(font.displayName, ignoreCase = true)
                            }
                        val itemCustom =
                            remember(settings.customFonts, font.customFontId) {
                                settings.customFonts.firstOrNull { it.id == font.customFontId }
                            }
                        val itemFontFamily =
                            remember(font.displayName, itemCustom) {
                                SystemFontCatalog.resolveComposeFontFamily(font.displayName, itemCustom)
                            }
                        Row(
                            modifier =
                                Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(if (isSelected) chrome.accentSoft else Color.Transparent)
                                    .clickable { onSelectFont(font) }
                                    .padding(horizontal = 10.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = font.displayName,
                                    fontFamily = itemFontFamily,
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal,
                                    color = if (isSelected) chrome.accent else chrome.ink,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                if (font.isCustom) {
                                    Text(
                                        text =
                                            stringResource(
                                                if (font.available) {
                                                    UiR.string.reader_font_imported
                                                } else {
                                                    UiR.string.reader_font_file_missing
                                                },
                                            ),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = if (font.available) chrome.inkMuted else MaterialTheme.colorScheme.error,
                                    )
                                }
                            }
                            if (font.isCustom) {
                                if (isSelected) {
                                    Icon(
                                        Lucide.Check,
                                        contentDescription = stringResource(UiR.string.action_selected),
                                        tint = chrome.accent,
                                        modifier = Modifier.size(18.dp),
                                    )
                                }
                            } else {
                                val canRemove = isCurated && settings.curatedFontFamilies.size > 1
                                IconButton(
                                    onClick = { onToggleCurated(font.displayName) },
                                    enabled = !isCurated || canRemove,
                                    modifier = Modifier.size(32.dp),
                                ) {
                                    Icon(
                                        imageVector = if (isCurated) Lucide.X else Lucide.Plus,
                                        contentDescription =
                                            stringResource(
                                                if (isCurated) UiR.string.reader_font_remove_list else UiR.string.reader_font_add_list,
                                            ),
                                        tint = if (isCurated) chrome.inkMuted else chrome.accent,
                                        modifier = Modifier.size(16.dp),
                                    )
                                }
                            }
                        }
                    }
                }
                OutlinedButton(
                    onClick = onImportFont,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Icon(Lucide.Upload, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(UiR.string.reader_import_font_file))
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(UiR.string.action_done), color = chrome.accent)
            }
        },
    )
}

internal fun formatCountdown(seconds: Int): String = "${seconds / 60}:${(seconds % 60).toString().padStart(2, '0')}"

private const val PERCENT_SCALE = 100f
private const val WEIGHT_STEP = 100
private const val SAMPLE_BASE_SP = 15f
private const val PREVIEW_REVEAL_EPSILON = 0.001f
private const val FONT_SCALE_STEP = 0.05f
private const val HEADING_MARGIN_STEP = 0.5f
private const val STEP_EPSILON = 0.0001f
private const val DISABLED_ICON_ALPHA = 0.35f
private const val STEPPER_BUTTON_SIZE_DP = 32
private const val LAYOUT_STEPPER_BUTTON_SIZE_DP = 28
private const val LAYOUT_SLIDER_HEIGHT_DP = 30
private const val LAYOUT_LINE_HEIGHT_STEP = 0.05f
private const val LAYOUT_PARAGRAPH_STEP = 0.05f
private const val LAYOUT_LETTER_SPACING_STEP = 0.01f
private const val LAYOUT_MARGIN_STEP = 2f
private const val COMPACT_ROW_GAP_DP = 8
private const val MIN_COMPACT_SLIDER_WIDTH_DP = 96
private const val TYPEFACE_PEEK_VISIBLE_CARDS = 3.7f
private const val TYPEFACE_CARD_GAP_DP = 8
private const val TYPEFACE_CARD_MIN_WIDTH_DP = 76
private const val TYPEFACE_CARD_MAX_WIDTH_DP = 112
private const val TYPEFACE_RIGHT_BLEED_DP = 16
private const val TYPEFACE_EDGE_FADE_DP = 28
private const val EDGE_FADE_ANIM_MS = 180
private const val DEFAULT_CUSTOM_KEEP_AWAKE_MINUTES = 15
private const val KEEP_AWAKE_QUICK_STEP_MINUTES = 5
private const val MAX_CUSTOM_KEEP_AWAKE_MINUTES = 720
private val CUSTOM_KEEP_AWAKE_PRESETS = listOf(5, 10, 15, 30, 60)
private const val DEFAULT_SAMPLE_TEXT = "The quick brown fox jumps over the lazy dog. 0123456789"

private tailrec fun Context.findReaderActivity(): Activity? =
    when (this) {
        is Activity -> this
        is ContextWrapper -> baseContext.findReaderActivity()
        else -> null
    }
