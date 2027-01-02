package com.linleon.reader.feature.reader

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.composables.icons.lucide.ArrowLeft
import com.composables.icons.lucide.ChevronRight
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.SlidersHorizontal
import com.composables.icons.lucide.Sun
import com.linleon.reader.core.ui.components.LocalQuietOpaqueSurfaceColor
import com.linleon.reader.core.ui.components.QuietGroupCard
import com.linleon.reader.core.ui.components.QuietSoftSwitch
import com.linleon.reader.core.ui.components.ReaderBackButton
import com.linleon.reader.core.ui.components.ReaderTopBar
import com.linleon.reader.core.ui.components.quietCardRowHighlight
import com.linleon.reader.core.ui.localizedLabel
import com.linleon.reader.core.ui.theme.QuietChromeTokens
import com.linleon.reader.core.ui.theme.QuietReaderPalettes
import com.linleon.reader.model.ReaderSettings
import com.linleon.reader.core.ui.R as UiR

private enum class ChromeCalloutKey {
    STATUS_BAR,
    BRIGHTNESS,
    FOOTER,
    BOTTOM_BAR,
    NAV_BAR,
}

private data class ChromeCalloutToggleSpec(
    val key: ChromeCalloutKey,
    val label: String,
    val checked: Boolean,
    val onToggle: (Boolean) -> Unit,
)

/**
 * Full-screen Reader Layout & Bars editor launched from Settings -> Reading.
 * Pairs a condensed visual phone schematic + leader-line toggles at the top
 * with the interactive drag-and-drop bar organizer below and a link to Gesture Studio.
 */
@Composable
fun ReaderLayoutStudioScreen(
    settings: ReaderSettings,
    onBack: () -> Unit,
    onUpdateSettings: ((ReaderSettings) -> ReaderSettings) -> Unit,
    onOpenGestureStudio: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val chrome =
        QuietReaderPalettes.deriveChrome(
            bg = MaterialTheme.colorScheme.background,
            ink = MaterialTheme.colorScheme.onBackground,
            accent = MaterialTheme.colorScheme.primary,
        )

    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = chrome.bg,
        topBar = {
            ReaderTopBar(
                title = stringResource(UiR.string.settings_reader_layout),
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
                    if (settings.withResetReaderLayoutDefaults() != settings) {
                        TextButton(
                            onClick = { onUpdateSettings { it.withResetReaderLayoutDefaults() } },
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
                    .padding(padding)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            ReaderLayoutSettingsContent(
                settings = settings,
                chrome = chrome,
                isTextBook = true,
                onUpdateSettings = onUpdateSettings,
                onOpenGestureStudio = onOpenGestureStudio,
            )

            Spacer(Modifier.height(16.dp))
        }
    }
}

/** Resets every reader chrome toggle and bar placement back to defaults. */
internal fun ReaderSettings.withResetReaderLayoutDefaults(): ReaderSettings =
    copy(
        showReaderBottomTabBar = true,
        showFloatingLightingControl = true,
        showFooterBar = true,
        hideReaderStatusBar = false,
        hideReaderNavigationBar = false,
        readerBottomBarItems = ReaderSettings.DEFAULT_READER_BOTTOM_BAR_ITEMS,
        readerTopBarItems = ReaderSettings.DEFAULT_READER_TOP_BAR_ITEMS,
        readerMenuOrder = emptyList(),
        readerHiddenControls = ReaderSettings.DEFAULT_READER_HIDDEN_CONTROLS,
    )

/** Resets Menu & bars placement and hidden items back to defaults without changing chrome toggles. */
internal fun ReaderSettings.withResetReaderControlsDefaults(): ReaderSettings =
    copy(
        readerBottomBarItems = ReaderSettings.DEFAULT_READER_BOTTOM_BAR_ITEMS,
        readerTopBarItems = ReaderSettings.DEFAULT_READER_TOP_BAR_ITEMS,
        readerMenuOrder = emptyList(),
        readerHiddenControls = ReaderSettings.DEFAULT_READER_HIDDEN_CONTROLS,
    )

/**
 * Shared Reader Layout & Bars editor body used by both Settings -> Reading -> Reader Layout
 * ([ReaderLayoutStudioScreen]) and the in-reader popup ([CustomizeReaderControlsDialog])
 * so both entry points share the exact same schematic visual design and controls.
 */
@Composable
internal fun ReaderLayoutSettingsContent(
    settings: ReaderSettings,
    chrome: QuietChromeTokens,
    isTextBook: Boolean,
    onUpdateSettings: ((ReaderSettings) -> ReaderSettings) -> Unit,
    onOpenGestureStudio: () -> Unit,
    showGestureStudioShortcut: Boolean = true,
) {
    ReaderChromeCalloutCard(
        settings = settings,
        chrome = chrome,
        onUpdateSettings = onUpdateSettings,
    )

    ReaderLayoutEditorBody(
        settings = settings,
        chrome = chrome,
        isTextBook = isTextBook,
        showChromeToggles = false,
        onUpdateSettings = onUpdateSettings,
    )

    if (settings.showFooterBar) {
        QuietGroupCard(chrome = chrome) {
            Text(
                text = stringResource(UiR.string.reader_bottom_status_bar),
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                color = chrome.ink,
            )
            FooterStatusBarBuilder(
                settings = settings,
                chrome = chrome,
                onUpdateSettings = onUpdateSettings,
            )
        }
    }

    if (showGestureStudioShortcut) {
        QuietGroupCard(chrome = chrome) {
            GestureSettingsNavRow(
                presetLabel = settings.gestureConfig.preset.localizedLabel(),
                chrome = chrome,
                onClick = onOpenGestureStudio,
            )
        }
    }
}

@Composable
private fun ReaderChromeCalloutCard(
    settings: ReaderSettings,
    chrome: QuietChromeTokens,
    onUpdateSettings: ((ReaderSettings) -> ReaderSettings) -> Unit,
) {
    val toggleSpecs =
        listOf(
            ChromeCalloutToggleSpec(
                key = ChromeCalloutKey.STATUS_BAR,
                label = stringResource(UiR.string.reader_layout_short_status_bar),
                checked = !settings.hideReaderStatusBar,
                onToggle = { show -> onUpdateSettings { it.copy(hideReaderStatusBar = !show) } },
            ),
            ChromeCalloutToggleSpec(
                key = ChromeCalloutKey.BRIGHTNESS,
                label = stringResource(UiR.string.reader_layout_short_brightness),
                checked = settings.showFloatingLightingControl,
                onToggle = { show -> onUpdateSettings { it.copy(showFloatingLightingControl = show) } },
            ),
            ChromeCalloutToggleSpec(
                key = ChromeCalloutKey.FOOTER,
                label = stringResource(UiR.string.reader_layout_short_footer),
                checked = settings.showFooterBar,
                onToggle = { show -> onUpdateSettings { it.copy(showFooterBar = show) } },
            ),
            ChromeCalloutToggleSpec(
                key = ChromeCalloutKey.BOTTOM_BAR,
                label = stringResource(UiR.string.reader_layout_short_bottom_bar),
                checked = settings.showReaderBottomTabBar,
                onToggle = { show -> onUpdateSettings { it.copy(showReaderBottomTabBar = show) } },
            ),
            ChromeCalloutToggleSpec(
                key = ChromeCalloutKey.NAV_BAR,
                label = stringResource(UiR.string.reader_layout_short_nav_bar),
                checked = !settings.hideReaderNavigationBar,
                onToggle = { show -> onUpdateSettings { it.copy(hideReaderNavigationBar = !show) } },
            ),
        )

    var cardOrigin by remember { mutableStateOf(Offset.Zero) }
    val previewBounds = remember { mutableStateMapOf<ChromeCalloutKey, Rect>() }
    val controlBounds = remember { mutableStateMapOf<ChromeCalloutKey, Rect>() }

    QuietGroupCard(
        chrome = chrome,
        horizontalPadding = 12.dp,
        verticalPadding = 12.dp,
    ) {
        Box(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .onGloballyPositioned { coords ->
                        cardOrigin = coords.positionInRoot()
                    },
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(24.dp),
            ) {
                CondensedReaderSchematic(
                    settings = settings,
                    chrome = chrome,
                    onRegionBounds = { key, rect -> previewBounds[key] = rect },
                    modifier = Modifier.width(108.dp),
                )
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    toggleSpecs.forEach { spec ->
                        CompactChromeToggleRow(
                            spec = spec,
                            chrome = chrome,
                            modifier =
                                Modifier.onGloballyPositioned { coords ->
                                    controlBounds[spec.key] = coords.unclippedBoundsInRoot()
                                },
                        )
                    }
                }
            }
            CalloutLeaderLinesOverlay(
                specs = toggleSpecs,
                cardOrigin = cardOrigin,
                previewBounds = previewBounds,
                controlBounds = controlBounds,
                chrome = chrome,
                modifier = Modifier.matchParentSize(),
            )
        }
    }
}

@Composable
private fun CondensedReaderSchematic(
    settings: ReaderSettings,
    chrome: QuietChromeTokens,
    onRegionBounds: (ChromeCalloutKey, Rect) -> Unit,
    modifier: Modifier = Modifier,
) {
    val showStatus = !settings.hideReaderStatusBar
    val showBrightness = settings.showFloatingLightingControl
    val showFooter = settings.showFooterBar
    val showBottomBar = settings.showReaderBottomTabBar
    val showNavBar = !settings.hideReaderNavigationBar

    val shellShape = RoundedCornerShape(18.dp)
    val screenShape = RoundedCornerShape(13.dp)
    val statusAlpha by animateFloatAsState(if (showStatus) 1f else 0.10f, label = "status alpha")
    val brightnessAlpha by animateFloatAsState(if (showBrightness) 1f else 0.16f, label = "brightness alpha")
    val footerAlpha by animateFloatAsState(if (showFooter) 1f else 0.2f, label = "footer alpha")
    val bottomAlpha by animateFloatAsState(if (showBottomBar) 1f else 0.2f, label = "bottom alpha")
    val navAlpha by animateFloatAsState(if (showNavBar) 1f else 0.2f, label = "nav alpha")

    val barColor = chrome.card
    val paperColor = chrome.bg
    val lineColor = chrome.ink.copy(alpha = 0.16f)

    Box(
        modifier =
            modifier
                .height(200.dp)
                .clip(shellShape)
                .background(if (chrome.isDark) Color(0xFF0E0F12) else Color(0xFF2B2824))
                .border(1.dp, chrome.border, shellShape)
                .padding(5.dp),
    ) {
        val miniTextLineHeightStyle =
            LineHeightStyle(
                alignment = LineHeightStyle.Alignment.Center,
                trim = LineHeightStyle.Trim.Both,
            )
        val miniPlatformStyle = PlatformTextStyle(includeFontPadding = false)
        Column(
            modifier =
                Modifier
                    .fillMaxSize()
                    .clip(screenShape)
                    .background(paperColor),
        ) {
            // 1. Status bar (time, signal, Wi-Fi, battery)
            Row(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .height(12.dp)
                        .alpha(statusAlpha)
                        .background(if (showStatus) barColor else Color.Transparent)
                        .padding(horizontal = 7.dp)
                        .onGloballyPositioned { coords ->
                            onRegionBounds(ChromeCalloutKey.STATUS_BAR, coords.unclippedBoundsInRoot())
                        },
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "9:41", // i18n-ignore
                    style =
                        TextStyle(
                            fontSize = 5.5.sp,
                            lineHeight = 5.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            platformStyle = miniPlatformStyle,
                            lineHeightStyle = miniTextLineHeightStyle,
                        ),
                    color = chrome.ink.copy(alpha = 0.85f),
                    maxLines = 1,
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    MiniSignalBars(color = chrome.ink.copy(alpha = 0.8f), height = 4.6.dp)
                    MiniWifiIcon(color = chrome.ink.copy(alpha = 0.8f), height = 4.6.dp)
                    MiniBatteryIcon(color = chrome.ink.copy(alpha = 0.8f), fillFraction = 0.82f, height = 4.6.dp)
                }
            }

            // 2. Thin top bar indicator
            Row(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .height(22.dp)
                        .background(barColor.copy(alpha = barColor.alpha * 0.85f))
                        .padding(horizontal = 8.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(Modifier.size(width = 24.dp, height = 4.dp).clip(CircleShape).background(chrome.inkMuted.copy(alpha = 0.5f)))
                Row(horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                    repeat(3) {
                        Box(Modifier.size(5.dp).clip(CircleShape).background(chrome.inkMuted.copy(alpha = 0.45f)))
                    }
                }
            }

            // 3. Condensed middle reading area + left-edge openable brightness pill
            Box(
                modifier =
                    Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .padding(vertical = 6.dp),
            ) {
                Column(
                    modifier = Modifier.fillMaxSize().padding(start = 18.dp, end = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(7.dp, Alignment.CenterVertically),
                ) {
                    Box(
                        Modifier
                            .fillMaxWidth(0.92f)
                            .height(4.5.dp)
                            .clip(CircleShape)
                            .background(lineColor),
                    )
                    Box(
                        Modifier
                            .fillMaxWidth(0.76f)
                            .height(4.5.dp)
                            .clip(CircleShape)
                            .background(lineColor),
                    )
                    Box(
                        Modifier
                            .fillMaxWidth(0.86f)
                            .height(4.5.dp)
                            .clip(CircleShape)
                            .background(lineColor),
                    )
                    Box(
                        Modifier
                            .fillMaxWidth(0.60f)
                            .height(4.5.dp)
                            .clip(CircleShape)
                            .background(lineColor),
                    )
                }
                val brightnessPillShape = RoundedCornerShape(topEnd = 6.dp, bottomEnd = 6.dp)
                Box(
                    modifier =
                        Modifier
                            .align(Alignment.CenterStart)
                            .width(12.dp)
                            .height(22.dp)
                            .alpha(brightnessAlpha)
                            .clip(brightnessPillShape)
                            .background(if (showBrightness) chrome.accentSoft else chrome.card)
                            .border(
                                0.75.dp,
                                if (showBrightness) chrome.accent else chrome.border,
                                brightnessPillShape,
                            ).onGloballyPositioned { coords ->
                                onRegionBounds(ChromeCalloutKey.BRIGHTNESS, coords.unclippedBoundsInRoot())
                            },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Lucide.Sun,
                        contentDescription = null,
                        tint = if (showBrightness) chrome.accent else chrome.inkMuted,
                        modifier = Modifier.size(7.dp),
                    )
                }
            }

            // 4. Reading status footer (progress bar, chapter, percentage, battery)
            Column(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .height(24.dp)
                        .alpha(footerAlpha)
                        .background(if (showFooter) barColor.copy(alpha = barColor.alpha * 0.55f) else Color.Transparent)
                        .padding(horizontal = 7.dp, vertical = 3.5.dp)
                        .onGloballyPositioned { coords ->
                            onRegionBounds(ChromeCalloutKey.FOOTER, coords.unclippedBoundsInRoot())
                        },
                verticalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterVertically),
            ) {
                Box(
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .height(2.dp)
                            .clip(CircleShape)
                            .background(chrome.inkMuted.copy(alpha = 0.22f)),
                ) {
                    Box(
                        modifier =
                            Modifier
                                .fillMaxWidth(0.39f)
                                .height(2.dp)
                                .clip(CircleShape)
                                .background(chrome.accent.copy(alpha = 0.85f)),
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "Ch. 1", // i18n-ignore
                        style =
                            TextStyle(
                                fontSize = 5.5.sp,
                                lineHeight = 5.5.sp,
                                fontWeight = FontWeight.Medium,
                                platformStyle = miniPlatformStyle,
                                lineHeightStyle = miniTextLineHeightStyle,
                            ),
                        color = chrome.inkMuted.copy(alpha = 0.9f),
                        maxLines = 1,
                    )
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(2.5.dp),
                    ) {
                        Text(
                            text = "39%", // i18n-ignore
                            style =
                                TextStyle(
                                    fontSize = 5.5.sp,
                                    lineHeight = 5.5.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    platformStyle = miniPlatformStyle,
                                    lineHeightStyle = miniTextLineHeightStyle,
                                ),
                            color = chrome.accent.copy(alpha = 0.9f),
                            maxLines = 1,
                        )
                        MiniBatteryIcon(
                            color = chrome.inkMuted.copy(alpha = 0.85f),
                            fillFraction = 0.72f,
                            height = 4.8.dp,
                        )
                    }
                }
            }

            // 5. Bottom tab bar
            Row(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .height(24.dp)
                        .alpha(bottomAlpha)
                        .background(if (showBottomBar) barColor else Color.Transparent)
                        .padding(horizontal = 6.dp, vertical = 4.dp)
                        .onGloballyPositioned { coords ->
                            onRegionBounds(ChromeCalloutKey.BOTTOM_BAR, coords.unclippedBoundsInRoot())
                        },
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                repeat(4) {
                    Box(
                        modifier =
                            Modifier
                                .weight(1f)
                                .fillMaxHeight()
                                .clip(RoundedCornerShape(4.dp))
                                .background(chrome.inkMuted.copy(alpha = 0.25f)),
                    )
                }
            }

            // 6. System navigation bar pill
            Box(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .height(12.dp)
                        .alpha(navAlpha)
                        .background(if (showNavBar) barColor else Color.Transparent)
                        .onGloballyPositioned { coords ->
                            onRegionBounds(ChromeCalloutKey.NAV_BAR, coords.unclippedBoundsInRoot())
                        },
                contentAlignment = Alignment.Center,
            ) {
                Box(
                    modifier =
                        Modifier
                            .size(width = 34.dp, height = 3.dp)
                            .clip(CircleShape)
                            .background(chrome.inkMuted.copy(alpha = 0.85f)),
                )
            }
        }
    }
}

@Composable
private fun CompactChromeToggleRow(
    spec: ChromeCalloutToggleSpec,
    chrome: QuietChromeTokens,
    modifier: Modifier = Modifier,
) {
    val bgColor by animateColorAsState(
        targetValue = if (spec.checked) chrome.accentSoft else chrome.card.copy(alpha = chrome.card.alpha * 0.55f),
        label = "chrome toggle bg",
    )
    val borderColor by animateColorAsState(
        targetValue = if (spec.checked) chrome.accent.copy(alpha = 0.45f) else chrome.border,
        label = "chrome toggle border",
    )
    val dotColor by animateColorAsState(
        targetValue = if (spec.checked) chrome.accent else chrome.inkMuted.copy(alpha = 0.4f),
        label = "chrome toggle dot",
    )

    val resolvedRowBg = bgColor.compositeOver(LocalQuietOpaqueSurfaceColor.current ?: chrome.surface)
    Row(
        modifier =
            modifier
                .fillMaxWidth()
                .height(34.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(bgColor)
                .border(1.dp, borderColor, RoundedCornerShape(10.dp))
                .clickable { spec.onToggle(!spec.checked) }
                .padding(start = 10.dp, end = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Row(
            modifier = Modifier.weight(1f),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(7.dp),
        ) {
            Box(Modifier.size(6.dp).clip(CircleShape).background(dotColor))
            Text(
                text = spec.label,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = if (spec.checked) FontWeight.SemiBold else FontWeight.Medium,
                color = if (spec.checked) chrome.ink else chrome.inkMuted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        CompositionLocalProvider(LocalQuietOpaqueSurfaceColor provides resolvedRowBg) {
            QuietSoftSwitch(
                checked = spec.checked,
                onCheckedChange = spec.onToggle,
                chrome = chrome,
            )
        }
    }
}

@Composable
private fun CalloutLeaderLinesOverlay(
    specs: List<ChromeCalloutToggleSpec>,
    cardOrigin: Offset,
    previewBounds: Map<ChromeCalloutKey, Rect>,
    controlBounds: Map<ChromeCalloutKey, Rect>,
    chrome: QuietChromeTokens,
    modifier: Modifier = Modifier,
) {
    val activeColor = chrome.accent.copy(alpha = 0.72f)
    val inactiveColor = chrome.inkMuted.copy(alpha = 0.35f)

    Canvas(modifier = modifier.clipToBounds()) {
        val dashedEffect = PathEffect.dashPathEffect(floatArrayOf(8f, 8f), 0f)
        specs.forEach { spec ->
            val src = previewBounds[spec.key] ?: return@forEach
            val dst = controlBounds[spec.key] ?: return@forEach
            if (src.width <= 0f || src.height <= 0f || dst.width <= 0f || dst.height <= 0f) return@forEach
            val start = Offset(src.right - cardOrigin.x, src.center.y - cardOrigin.y)
            val end = Offset(dst.left - cardOrigin.x, dst.center.y - cardOrigin.y)
            val span = ((end.x - start.x) * 0.5f).coerceAtLeast(18f)
            val path =
                Path().apply {
                    moveTo(start.x, start.y)
                    cubicTo(start.x + span, start.y, end.x - span, end.y, end.x, end.y)
                }
            val color = if (spec.checked) activeColor else inactiveColor
            drawPath(
                path = path,
                color = color,
                style =
                    Stroke(
                        width = if (spec.checked) 2.5f else 2f,
                        cap = StrokeCap.Round,
                        pathEffect = if (spec.checked) null else dashedEffect,
                    ),
            )
            drawCircle(color = color, radius = 4f, center = start)
            drawCircle(color = color, radius = 4f, center = end)
        }
    }
}

@Composable
private fun MiniSignalBars(
    color: Color,
    height: Dp = 5.5.dp,
    strokeWidth: Dp = 0.8.dp,
) {
    Canvas(modifier = Modifier.size(width = height * 1.28f, height = height)) {
        val barWidth = strokeWidth.toPx().coerceAtMost(size.width / 4.5f)
        val gap = (size.width - barWidth * 4f) / 3f
        val heights = floatArrayOf(0.35f, 0.56f, 0.78f, 1.0f)
        heights.forEachIndexed { i, frac ->
            val h = size.height * frac
            drawRoundRect(
                color = color,
                topLeft = Offset(i * (barWidth + gap), size.height - h),
                size = Size(barWidth, h),
                cornerRadius = CornerRadius(barWidth / 2f, barWidth / 2f),
            )
        }
    }
}

@Composable
private fun MiniWifiIcon(
    color: Color,
    height: Dp = 5.5.dp,
    strokeWidth: Dp = 0.8.dp,
) {
    Canvas(modifier = Modifier.size(width = height * 1.28f, height = height)) {
        val stroke = strokeWidth.toPx()
        val cx = size.width / 2f
        val bottomY = size.height - stroke * 0.45f
        drawCircle(
            color = color,
            radius = stroke * 0.6f,
            center = Offset(cx, bottomY - stroke * 0.15f),
        )
        listOf(size.height * 0.46f, size.height * 0.86f).forEach { radius ->
            drawArc(
                color = color,
                startAngle = -140f,
                sweepAngle = 100f,
                useCenter = false,
                topLeft = Offset(cx - radius, bottomY - radius),
                size = Size(radius * 2f, radius * 2f),
                style = Stroke(width = stroke, cap = StrokeCap.Round),
            )
        }
    }
}

@Composable
private fun MiniBatteryIcon(
    color: Color,
    fillFraction: Float,
    height: Dp = 5.5.dp,
    strokeWidth: Dp = 0.8.dp,
) {
    Canvas(modifier = Modifier.size(width = height * 1.9f, height = height)) {
        val stroke = strokeWidth.toPx()
        val nubWidth = stroke
        val nubGap = 0.45.dp.toPx()
        val bodyWidth = size.width - nubWidth - nubGap
        drawRoundRect(
            color = color,
            topLeft = Offset(stroke / 2f, stroke / 2f),
            size = Size(bodyWidth - stroke, size.height - stroke),
            cornerRadius = CornerRadius(1.0.dp.toPx(), 1.0.dp.toPx()),
            style = Stroke(width = stroke),
        )
        val innerPad = stroke * 1.35f
        val innerW = (bodyWidth - innerPad * 2f).coerceAtLeast(1f) * fillFraction.coerceIn(0f, 1f)
        val innerH = (size.height - innerPad * 2f).coerceAtLeast(1f)
        drawRoundRect(
            color = color,
            topLeft = Offset(innerPad, innerPad),
            size = Size(innerW, innerH),
            cornerRadius = CornerRadius(0.45.dp.toPx(), 0.45.dp.toPx()),
        )
        val nubH = size.height * 0.42f
        drawRoundRect(
            color = color,
            topLeft = Offset(bodyWidth + nubGap, (size.height - nubH) / 2f),
            size = Size(nubWidth, nubH),
            cornerRadius = CornerRadius(0.4.dp.toPx(), 0.4.dp.toPx()),
        )
    }
}

@Composable
internal fun GestureSettingsNavRow(
    presetLabel: String,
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
                Lucide.SlidersHorizontal,
                contentDescription = null,
                modifier = Modifier.size(17.dp),
                tint = chrome.accent,
            )
        }
        Text(
            text = stringResource(UiR.string.settings_gestures),
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.Medium,
            color = chrome.ink,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f).padding(horizontal = 12.dp),
        )
        Text(
            text = presetLabel,
            style = MaterialTheme.typography.labelMedium,
            color = chrome.inkMuted,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(end = 6.dp),
        )
        Icon(
            Lucide.ChevronRight,
            contentDescription = null,
            modifier = Modifier.size(18.dp),
            tint = chrome.inkMuted,
        )
    }
}
