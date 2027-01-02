package com.linleon.reader.feature.reader

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.composables.icons.lucide.ArrowLeft
import com.composables.icons.lucide.Lucide
import com.linleon.reader.core.ui.components.ReaderBackButton
import com.linleon.reader.core.ui.components.ReaderTopBar
import com.linleon.reader.core.ui.theme.LocalReaderIsDark
import com.linleon.reader.core.ui.theme.QuietChromeTokens
import com.linleon.reader.core.ui.theme.QuietReaderPalettes
import com.linleon.reader.core.ui.theme.ReaderThemeResolver
import com.linleon.reader.feature.reader.style.SystemFontCatalog
import com.linleon.reader.feature.reader.style.readerBackgroundTexture
import com.linleon.reader.model.ReaderSettings
import com.linleon.reader.model.ReadingMode
import com.linleon.reader.model.TextAlignment
import kotlinx.coroutines.launch
import kotlin.math.roundToInt
import com.linleon.reader.core.ui.R as UiR

private const val DEFAULT_PREVIEW_BASE_SP = 16f

/**
 * Settings-level Reader Defaults studio featuring a live mini sample-text reader
 * pinned above the reused [ReaderStyleDrawerContent] (Theme, Font, Layout, Nav tabs).
 */
@Composable
fun ReaderDefaultsStudioScreen(
    settings: ReaderSettings,
    onBack: () -> Unit,
    onUpdateSettings: ((ReaderSettings) -> ReaderSettings) -> Unit,
    onPickCustomFont: () -> Unit = {},
    onOpenThemeStudio: () -> Unit = {},
    onOpenGestureStudio: () -> Unit = {},
    onOpenLayoutStudio: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val chrome =
        QuietReaderPalettes.deriveChrome(
            bg = MaterialTheme.colorScheme.background,
            ink = MaterialTheme.colorScheme.onBackground,
            accent = MaterialTheme.colorScheme.primary,
        )
    val sampleBody = stringResource(UiR.string.reader_defaults_sample_body)
    var activeTab by remember { mutableIntStateOf(0) }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = chrome.bg,
        topBar = {
            ReaderTopBar(
                title = stringResource(UiR.string.settings_reader_defaults),
                onTitleClick = onBack,
                navigationIcon = {
                    ReaderBackButton(onClick = onBack) {
                        Icon(
                            Lucide.ArrowLeft,
                            contentDescription = stringResource(UiR.string.action_back),
                            tint = chrome.ink,
                        )
                    }
                },
                actions = {
                    val resetDefaults =
                        settings.copy(
                            fontFamily = "System Serif",
                            fontSizeScale = ReaderSettings.DEFAULT_FONT_SCALE,
                            lineHeight = ReaderSettings.DEFAULT_LINE_HEIGHT,
                            paragraphSpacingEm = ReaderSettings.DEFAULT_PARAGRAPH_SPACING,
                            letterSpacingEm = 0f,
                            horizontalMarginDp = ReaderSettings.DEFAULT_HORIZONTAL_MARGIN_DP,
                            verticalMarginDp = ReaderSettings.DEFAULT_VERTICAL_MARGIN_DP,
                            textAlignment = TextAlignment.JUSTIFIED,
                            comicReadingMode = ReadingMode.PAGINATED_HORIZONTAL,
                            comicReadingDirectionRtl = true,
                        )
                    if (resetDefaults != settings) {
                        TextButton(
                            onClick = {
                                onUpdateSettings { current ->
                                    current.copy(
                                        fontFamily = "System Serif",
                                        fontSizeScale = ReaderSettings.DEFAULT_FONT_SCALE,
                                        lineHeight = ReaderSettings.DEFAULT_LINE_HEIGHT,
                                        paragraphSpacingEm = ReaderSettings.DEFAULT_PARAGRAPH_SPACING,
                                        letterSpacingEm = 0f,
                                        horizontalMarginDp = ReaderSettings.DEFAULT_HORIZONTAL_MARGIN_DP,
                                        verticalMarginDp = ReaderSettings.DEFAULT_VERTICAL_MARGIN_DP,
                                        textAlignment = TextAlignment.JUSTIFIED,
                                        comicReadingMode = ReadingMode.PAGINATED_HORIZONTAL,
                                        comicReadingDirectionRtl = true,
                                    )
                                }
                            },
                        ) {
                            Text(stringResource(UiR.string.action_reset), color = chrome.accent)
                        }
                    }
                },
            )
        },
    ) { padding ->
        Column(
            modifier =
                Modifier
                    .fillMaxSize()
                    .padding(padding),
        ) {
            if (activeTab == 4) {
                MiniComicReaderPreview(
                    settings = settings,
                    chrome = chrome,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                )
            } else {
                MiniSampleReaderPreview(
                    settings = settings,
                    chrome = chrome,
                    sampleTitle = stringResource(UiR.string.reader_defaults_sample_title),
                    sampleBody = sampleBody,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                )
            }
            ReaderStyleDrawerContent(
                settings = settings,
                chrome = chrome,
                isFixedLayout = false,
                sampleText = sampleBody,
                keepScreenOnRemainingSeconds = 0,
                onExtendKeepScreenOn = {},
                onSetKeepScreenOnMinutes = { minutes ->
                    onUpdateSettings {
                        it.copy(
                            keepScreenOnMinutes = minutes,
                            keepScreenOnWhileReading = false,
                        )
                    }
                },
                onCancelKeepScreenOn = {},
                onUpdateSettings = onUpdateSettings,
                onPickCustomFont = onPickCustomFont,
                includeMangaTab = true,
                onActiveTabChanged = { activeTab = it },
                onOpenThemeStudio = { onOpenThemeStudio() },
                onOpenGestureStudio = onOpenGestureStudio,
                onOpenCustomizeControls = onOpenLayoutStudio,
                modifier = Modifier.weight(1f),
            )
        }
    }
}

@Composable
private fun MiniSampleReaderPreview(
    settings: ReaderSettings,
    chrome: QuietChromeTokens,
    sampleTitle: String,
    sampleBody: String,
    modifier: Modifier = Modifier,
) {
    val isDark = LocalReaderIsDark.current
    val palette = remember(settings, isDark) { ReaderThemeResolver.resolve(settings, systemIsDark = isDark) }
    val customFont =
        remember(settings.customFonts, settings.customFontId) {
            settings.customFontId?.let { id -> settings.customFonts.firstOrNull { it.id == id } }
        }
    val fontFamily =
        remember(settings.fontFamily, customFont) {
            SystemFontCatalog.resolveComposeFontFamily(settings.fontFamily, customFont)
        }
    val textAlign =
        when (settings.textAlignment) {
            TextAlignment.START -> TextAlign.Start
            TextAlignment.JUSTIFIED -> TextAlign.Justify
            TextAlignment.CENTER -> TextAlign.Center
            TextAlignment.END -> TextAlign.End
        }
    val previewFontSize = (DEFAULT_PREVIEW_BASE_SP * settings.fontSizeScale).coerceIn(12f, 28f).sp
    val previewLineHeight = previewFontSize * settings.lineHeight.coerceIn(1.1f, 2.2f)
    val previewLetterSpacing = previewFontSize * settings.letterSpacingEm.coerceIn(-0.05f, 0.2f)
    val paragraphGap = (settings.paragraphSpacingEm * 10f).coerceIn(4f, 18f).dp
    val horizPad = (settings.horizontalMarginDp * 0.65f).coerceIn(10f, 36f).dp
    val vertPad = (settings.verticalMarginDp * 0.35f).coerceIn(8f, 22f).dp
    val shape = RoundedCornerShape(18.dp)

    val sampleParagraphs =
        remember(sampleBody) {
            sampleBody
                .split("\n\n")
                .map { it.trim() }
                .filter { it.isNotEmpty() }
                .ifEmpty { listOf(sampleBody) }
        }
    val pageCount = sampleParagraphs.size.coerceAtLeast(1)
    val scrollState = rememberScrollState()
    val pagerState = rememberPagerState(initialPage = 0, pageCount = { pageCount })
    val coroutineScope = rememberCoroutineScope()

    val isVerticalScroll = settings.readingMode == ReadingMode.CONTINUOUS_VERTICAL
    val progress =
        if (isVerticalScroll) {
            if (scrollState.maxValue > 0) {
                (scrollState.value.toFloat() / scrollState.maxValue).coerceIn(0f, 1f)
            } else {
                0f
            }
        } else {
            ((pagerState.currentPage + 1f) / pageCount).coerceIn(0f, 1f)
        }
    val currentPageNumber =
        if (isVerticalScroll) {
            (progress * (pageCount - 1)).roundToInt() + 1
        } else {
            pagerState.currentPage + 1
        }
    val progressPercentLabel = "${(progress * 100f).roundToInt()}%"
    val pageCounterLabel = "$currentPageNumber / $pageCount"

    Box(
        modifier =
            modifier
                .fillMaxWidth()
                .height(196.dp)
                .clip(shape)
                .readerBackgroundTexture(
                    baseColor = palette.backgroundColor,
                    texture = settings.backgroundTexture,
                    intensity = settings.sanitizedTextureIntensity,
                    isDark = palette.isDark,
                    customTexture = settings.activeCustomTexture,
                    textureScale = settings.sanitizedTextureScale,
                ).border(1.dp, chrome.border, shape),
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            if (isVerticalScroll) {
                Column(
                    modifier =
                        Modifier
                            .weight(1f)
                            .fillMaxWidth()
                            .verticalScroll(scrollState)
                            .padding(horizontal = horizPad, vertical = vertPad),
                    verticalArrangement = Arrangement.spacedBy(paragraphGap),
                ) {
                    Text(
                        text = sampleTitle,
                        fontFamily = fontFamily,
                        fontSize = (previewFontSize.value * 0.85f).sp,
                        fontWeight = FontWeight.SemiBold,
                        color = palette.textColor.copy(alpha = 0.72f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    sampleParagraphs.forEach { paragraph ->
                        Text(
                            text = paragraph,
                            fontFamily = fontFamily,
                            fontSize = previewFontSize,
                            lineHeight = previewLineHeight,
                            letterSpacing = previewLetterSpacing,
                            textAlign = textAlign,
                            color = palette.textColor,
                        )
                    }
                }
            } else {
                HorizontalPager(
                    state = pagerState,
                    beyondViewportPageCount = 1,
                    modifier =
                        Modifier
                            .weight(1f)
                            .fillMaxWidth()
                            .pointerInput(pagerState, pageCount) {
                                detectTapGestures { offset ->
                                    val width = size.width.toFloat().coerceAtLeast(1f)
                                    val ratio = offset.x / width
                                    when {
                                        ratio < 0.25f && pagerState.currentPage > 0 -> {
                                            coroutineScope.launch {
                                                pagerState.animateScrollToPage(pagerState.currentPage - 1)
                                            }
                                        }

                                        ratio > 0.75f && pagerState.currentPage < pageCount - 1 -> {
                                            coroutineScope.launch {
                                                pagerState.animateScrollToPage(pagerState.currentPage + 1)
                                            }
                                        }
                                    }
                                }
                            },
                ) { pageIndex ->
                    val pageScrollState = rememberScrollState()
                    Column(
                        modifier =
                            Modifier
                                .fillMaxSize()
                                .verticalScroll(pageScrollState)
                                .padding(horizontal = horizPad, vertical = vertPad),
                        verticalArrangement = Arrangement.spacedBy(paragraphGap),
                    ) {
                        if (pageIndex == 0) {
                            Text(
                                text = sampleTitle,
                                fontFamily = fontFamily,
                                fontSize = (previewFontSize.value * 0.85f).sp,
                                fontWeight = FontWeight.SemiBold,
                                color = palette.textColor.copy(alpha = 0.72f),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        Text(
                            text = sampleParagraphs[pageIndex],
                            fontFamily = fontFamily,
                            fontSize = previewFontSize,
                            lineHeight = previewLineHeight,
                            letterSpacing = previewLetterSpacing,
                            textAlign = textAlign,
                            color = palette.textColor,
                        )
                    }
                }
            }
            if (settings.showFooterBar) {
                val batteryPercent = rememberBatteryPercent(settings.showFooterBattery)
                val clockLabel = rememberFormattedClock(settings.footerTimeFormat)
                val tint = palette.textColor.copy(alpha = 0.55f)
                val rightParts =
                    buildList {
                        if (settings.showFooterProgress || settings.showFooterChapterProgress) {
                            add(if (settings.showFooterChapterProgress) "64%" else progressPercentLabel)
                        }
                        if (settings.showFooterPageNumber || settings.showFooterChapterPageNumber) {
                            add(if (settings.showFooterChapterPageNumber) "4 / 12" else pageCounterLabel)
                        }
                    }
                Column(
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .background(palette.backgroundColor.copy(alpha = 0.6f))
                            .padding(horizontal = 14.dp, vertical = 5.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    if (settings.showFooterSeparator) {
                        Box(
                            modifier =
                                Modifier
                                    .fillMaxWidth()
                                    .height(0.75.dp)
                                    .background(palette.textColor.copy(alpha = 0.16f)),
                        )
                    }
                    if (settings.showFooterProgressBar || settings.showFooterChapterProgressBar) {
                        val previewBarFraction = if (settings.showFooterChapterProgressBar) 0.64f else progress
                        Box(
                            modifier =
                                Modifier
                                    .fillMaxWidth()
                                    .height(2.5.dp)
                                    .clip(CircleShape)
                                    .background(palette.textColor.copy(alpha = 0.14f)),
                        ) {
                            Box(
                                modifier =
                                    Modifier
                                        .fillMaxWidth(previewBarFraction)
                                        .height(2.5.dp)
                                        .clip(CircleShape)
                                        .background(palette.textColor.copy(alpha = 0.48f)),
                            )
                        }
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = if (settings.showFooterChapter) sampleTitle else "",
                            style = MaterialTheme.typography.labelSmall,
                            color = tint,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                        ) {
                            if (rightParts.isNotEmpty()) {
                                Text(
                                    text = rightParts.joinToString(" · "),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = tint,
                                )
                            }
                            if (batteryPercent != null) {
                                BatteryLevelIcon(
                                    percent = batteryPercent,
                                    tint = tint,
                                )
                            }
                            if (clockLabel.isNotBlank()) {
                                Text(
                                    text = clockLabel,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = tint,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun MiniComicReaderPreview(
    settings: ReaderSettings,
    chrome: QuietChromeTokens,
    modifier: Modifier = Modifier,
) {
    val isDark = LocalReaderIsDark.current
    val palette = remember(settings, isDark) { ReaderThemeResolver.resolve(settings, systemIsDark = isDark) }
    val shape = RoundedCornerShape(18.dp)
    val pageCount = 4
    val isVerticalScroll = settings.comicReadingMode == ReadingMode.CONTINUOUS_VERTICAL
    val isRtl = settings.comicReadingDirectionRtl
    val scrollState = rememberScrollState()
    val pagerState = rememberPagerState(initialPage = 0, pageCount = { pageCount })
    val coroutineScope = rememberCoroutineScope()

    val progress =
        if (isVerticalScroll) {
            if (scrollState.maxValue > 0) {
                (scrollState.value.toFloat() / scrollState.maxValue).coerceIn(0f, 1f)
            } else {
                0.25f
            }
        } else {
            ((pagerState.currentPage + 1f) / pageCount).coerceIn(0f, 1f)
        }
    val currentPageNumber =
        if (isVerticalScroll) {
            (progress * (pageCount - 1)).roundToInt() + 1
        } else {
            pagerState.currentPage + 1
        }
    val badgeText =
        if (isVerticalScroll) {
            stringResource(UiR.string.reader_manga_preview_webtoon)
        } else if (isRtl) {
            stringResource(UiR.string.comic_direction_rtl)
        } else {
            stringResource(UiR.string.comic_direction_ltr)
        }

    Box(
        modifier =
            modifier
                .fillMaxWidth()
                .height(196.dp)
                .clip(shape)
                .readerBackgroundTexture(
                    baseColor = palette.backgroundColor,
                    texture = settings.backgroundTexture,
                    intensity = settings.sanitizedTextureIntensity,
                    isDark = palette.isDark,
                    customTexture = settings.activeCustomTexture,
                    textureScale = settings.sanitizedTextureScale,
                ).border(1.dp, chrome.border, shape),
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                if (isVerticalScroll) {
                    Column(
                        modifier =
                            Modifier
                                .fillMaxSize()
                                .verticalScroll(scrollState)
                                .padding(horizontal = 24.dp, vertical = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        repeat(pageCount) { pageIndex ->
                            MiniMangaPageCard(
                                pageLabel = stringResource(UiR.string.reader_manga_preview_page, pageIndex + 1),
                                paletteText = palette.textColor,
                                accent = chrome.accent,
                                isWebtoon = true,
                                modifier = Modifier.fillMaxWidth().height(92.dp),
                            )
                        }
                    }
                } else {
                    HorizontalPager(
                        state = pagerState,
                        reverseLayout = isRtl,
                        beyondViewportPageCount = 1,
                        modifier =
                            Modifier
                                .fillMaxSize()
                                .pointerInput(pagerState, pageCount, isRtl) {
                                    detectTapGestures { offset ->
                                        val width = size.width.toFloat().coerceAtLeast(1f)
                                        val ratio = offset.x / width
                                        val goNext = if (isRtl) ratio < 0.35f else ratio > 0.65f
                                        val goPrev = if (isRtl) ratio > 0.65f else ratio < 0.35f
                                        when {
                                            goNext && pagerState.currentPage < pageCount - 1 -> {
                                                coroutineScope.launch {
                                                    pagerState.animateScrollToPage(pagerState.currentPage + 1)
                                                }
                                            }

                                            goPrev && pagerState.currentPage > 0 -> {
                                                coroutineScope.launch {
                                                    pagerState.animateScrollToPage(pagerState.currentPage - 1)
                                                }
                                            }
                                        }
                                    }
                                },
                    ) { pageIndex ->
                        Box(
                            modifier = Modifier.fillMaxSize().padding(horizontal = 24.dp, vertical = 12.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            MiniMangaPageCard(
                                pageLabel = stringResource(UiR.string.reader_manga_preview_page, pageIndex + 1),
                                paletteText = palette.textColor,
                                accent = chrome.accent,
                                isWebtoon = false,
                                modifier = Modifier.fillMaxHeight().width(126.dp),
                            )
                        }
                    }
                }
                Surface(
                    color = chrome.surface.copy(alpha = 0.92f),
                    shape = RoundedCornerShape(999.dp),
                    border = BorderStroke(1.dp, chrome.border),
                    modifier = Modifier.align(Alignment.TopEnd).padding(10.dp),
                ) {
                    Text(
                        text = badgeText,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = chrome.ink,
                        modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp),
                    )
                }
            }
            if (settings.showFooterBar) {
                val tint = palette.textColor.copy(alpha = 0.55f)
                Column(
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .background(palette.backgroundColor.copy(alpha = 0.6f))
                            .padding(horizontal = 14.dp, vertical = 5.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    if (settings.showFooterProgressBar || settings.showFooterChapterProgressBar) {
                        val previewBarFraction = if (settings.showFooterChapterProgressBar) 0.64f else progress
                        Box(
                            modifier =
                                Modifier
                                    .fillMaxWidth()
                                    .height(2.5.dp)
                                    .clip(CircleShape)
                                    .background(palette.textColor.copy(alpha = 0.14f)),
                        ) {
                            Box(
                                modifier =
                                    Modifier
                                        .fillMaxWidth(previewBarFraction)
                                        .height(2.5.dp)
                                        .clip(CircleShape)
                                        .background(palette.textColor.copy(alpha = 0.48f)),
                            )
                        }
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = stringResource(UiR.string.reader_tab_manga),
                            style = MaterialTheme.typography.labelSmall,
                            color = tint,
                        )
                        Text(
                            text = "$currentPageNumber / $pageCount",
                            style = MaterialTheme.typography.labelSmall,
                            color = tint,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun MiniMangaPageCard(
    pageLabel: String,
    paletteText: androidx.compose.ui.graphics.Color,
    accent: androidx.compose.ui.graphics.Color,
    isWebtoon: Boolean,
    modifier: Modifier = Modifier,
) {
    val frameColor = paletteText.copy(alpha = 0.16f)
    val panelFill = paletteText.copy(alpha = 0.06f)
    val accentFill = accent.copy(alpha = 0.14f)
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(10.dp),
        color = paletteText.copy(alpha = 0.04f),
        border = BorderStroke(1.dp, frameColor),
    ) {
        Column(
            modifier = Modifier.fillMaxSize().padding(8.dp),
            verticalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth().weight(if (isWebtoon) 1f else 0.48f),
                horizontalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                Box(
                    modifier =
                        Modifier
                            .weight(1.2f)
                            .fillMaxHeight()
                            .clip(RoundedCornerShape(4.dp))
                            .background(accentFill)
                            .border(0.75.dp, frameColor, RoundedCornerShape(4.dp)),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = pageLabel,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Medium,
                        color = paletteText.copy(alpha = 0.72f),
                    )
                }
                Box(
                    modifier =
                        Modifier
                            .weight(0.8f)
                            .fillMaxHeight()
                            .clip(RoundedCornerShape(4.dp))
                            .background(panelFill)
                            .border(0.75.dp, frameColor, RoundedCornerShape(4.dp)),
                )
            }
            if (!isWebtoon) {
                Row(
                    modifier = Modifier.fillMaxWidth().weight(0.52f),
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                ) {
                    Box(
                        modifier =
                            Modifier
                                .weight(0.7f)
                                .fillMaxHeight()
                                .clip(RoundedCornerShape(4.dp))
                                .background(panelFill)
                                .border(0.75.dp, frameColor, RoundedCornerShape(4.dp)),
                    )
                    Spacer(Modifier.width(0.dp))
                    Box(
                        modifier =
                            Modifier
                                .weight(1.3f)
                                .fillMaxHeight()
                                .clip(RoundedCornerShape(4.dp))
                                .background(panelFill)
                                .border(0.75.dp, frameColor, RoundedCornerShape(4.dp)),
                    )
                }
            }
        }
    }
}
