package com.linleon.reader.feature.reader

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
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
import com.linleon.reader.model.TextAlignment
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
                                )
                            }
                        },
                    ) {
                        Text(stringResource(UiR.string.action_reset), color = chrome.accent)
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
            MiniSampleReaderPreview(
                settings = settings,
                chrome = chrome,
                sampleTitle = stringResource(UiR.string.reader_defaults_sample_title),
                sampleBody = sampleBody,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
            )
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
    val horizPad = (settings.horizontalMarginDp * 0.65f).coerceIn(10f, 36f).dp
    val vertPad = (settings.verticalMarginDp * 0.35f).coerceIn(8f, 22f).dp
    val shape = RoundedCornerShape(18.dp)

    Box(
        modifier =
            modifier
                .fillMaxWidth()
                .height(176.dp)
                .clip(shape)
                .readerBackgroundTexture(
                    baseColor = palette.backgroundColor,
                    texture = settings.backgroundTexture,
                    intensity = settings.sanitizedTextureIntensity,
                    isDark = palette.isDark,
                    customTexture = settings.activeCustomTexture,
                ).border(1.dp, chrome.border, shape),
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            Column(
                modifier =
                    Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .padding(horizontal = horizPad, vertical = vertPad),
                verticalArrangement = Arrangement.spacedBy((settings.paragraphSpacingEm * 10f).coerceIn(4f, 18f).dp),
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
                Text(
                    text = sampleBody,
                    fontFamily = fontFamily,
                    fontSize = previewFontSize,
                    lineHeight = previewLineHeight,
                    letterSpacing = previewLetterSpacing,
                    textAlign = textAlign,
                    color = palette.textColor,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (settings.showFooterBar) {
                val batteryPercent = rememberBatteryPercent(settings.showFooterBattery)
                val clockLabel = rememberFormattedClock(settings.footerTimeFormat)
                val tint = palette.textColor.copy(alpha = 0.55f)
                val rightParts =
                    buildList {
                        if (settings.showFooterProgress) add("24%")
                        if (settings.showFooterPageNumber) add("12 / 50")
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
                    if (settings.showFooterProgressBar) {
                        Box(
                            modifier =
                                Modifier
                                    .fillMaxWidth()
                                    .height(2.5.dp)
                                    .clip(androidx.compose.foundation.shape.CircleShape)
                                    .background(palette.textColor.copy(alpha = 0.14f)),
                        ) {
                            Box(
                                modifier =
                                    Modifier
                                        .fillMaxWidth(0.24f)
                                        .height(2.5.dp)
                                        .clip(androidx.compose.foundation.shape.CircleShape)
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
