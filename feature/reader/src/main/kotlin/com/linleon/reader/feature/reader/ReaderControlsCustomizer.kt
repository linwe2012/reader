package com.linleon.reader.feature.reader

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.composables.icons.lucide.Bookmark
import com.composables.icons.lucide.BookmarkCheck
import com.composables.icons.lucide.ChevronsDown
import com.composables.icons.lucide.Focus
import com.composables.icons.lucide.FolderPlus
import com.composables.icons.lucide.Heading
import com.composables.icons.lucide.Languages
import com.composables.icons.lucide.List
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Search
import com.composables.icons.lucide.Sun
import com.composables.icons.lucide.Volume2
import com.composables.icons.lucide.X
import com.linleon.reader.core.ui.components.ApplyGlassWindowBlur
import com.linleon.reader.core.ui.components.LocalQuietGlassContentColor
import com.linleon.reader.core.ui.components.LocalQuietGlassEnabled
import com.linleon.reader.core.ui.components.LocalQuietGlassRuntimePolicy
import com.linleon.reader.core.ui.components.QUIET_MODAL_SPRING_DAMPING
import com.linleon.reader.core.ui.components.QUIET_MODAL_SPRING_STIFFNESS
import com.linleon.reader.core.ui.components.QuietGlassSurface
import com.linleon.reader.core.ui.components.QuietGlassTier
import com.linleon.reader.core.ui.components.QuietMaterialRole
import com.linleon.reader.core.ui.components.QuietModalDialog
import com.linleon.reader.core.ui.components.QuietUnderlineTabs
import com.linleon.reader.core.ui.components.adaptedForQuietGlass
import com.linleon.reader.core.ui.components.rememberQuietGlassRuntimePolicy
import com.linleon.reader.core.ui.theme.QuietChromeTokens
import com.linleon.reader.model.ReaderSettings
import com.linleon.reader.model.ReadingMode
import com.linleon.reader.core.ui.R as UiR

/** Reader controls that users can freely place in the Top Bar, Bottom Tab Bar, or ⋯ Overflow Menu. */
internal enum class ReaderControlItem(
    val id: String,
    val label: String,
    val isPanel: Boolean,
    val textBookOnly: Boolean = false,
) {
    CHAPTERS(id = "chapters", label = "Contents", isPanel = true), // i18n-ignore
    STYLE(id = "style", label = "Appearance", isPanel = true), // i18n-ignore
    LIGHTING(id = "lighting", label = "Lighting", isPanel = true), // i18n-ignore
    VOICE(id = "voice", label = "Read aloud", isPanel = true), // i18n-ignore
    SEARCH(id = "search", label = "Search", isPanel = false), // i18n-ignore
    LOOKUP(id = "lookup", label = "Dictionary & Translate", isPanel = false), // i18n-ignore
    BOOKMARK(id = "bookmark", label = "Bookmark", isPanel = false), // i18n-ignore
    COLLECTIONS(id = "collections", label = "Collections", isPanel = false), // i18n-ignore
    AUTO_SCROLL(id = "auto_scroll", label = "Auto scroll", isPanel = false), // i18n-ignore
    FOCUS(id = "focus", label = "Focus mode", isPanel = false), // i18n-ignore
    HEADINGS(id = "headings", label = "Headings", isPanel = false, textBookOnly = true), // i18n-ignore
    ;

    companion object {
        fun fromId(id: String): ReaderControlItem? = entries.firstOrNull { it.id == id }
    }
}

@Composable
internal fun ReaderControlItem.localizedLabel(): String =
    when (this) {
        ReaderControlItem.CHAPTERS -> stringResource(UiR.string.reader_nav_contents)
        ReaderControlItem.STYLE -> stringResource(UiR.string.reader_nav_appearance)
        ReaderControlItem.LIGHTING -> stringResource(UiR.string.reader_control_lighting)
        ReaderControlItem.VOICE -> stringResource(UiR.string.read_aloud)
        ReaderControlItem.SEARCH -> stringResource(UiR.string.reader_control_search)
        ReaderControlItem.LOOKUP -> stringResource(UiR.string.reader_lookup_dictionary)
        ReaderControlItem.BOOKMARK -> stringResource(UiR.string.reader_control_bookmark)
        ReaderControlItem.COLLECTIONS -> stringResource(UiR.string.reader_control_collections)
        ReaderControlItem.AUTO_SCROLL -> stringResource(UiR.string.reader_control_auto_scroll)
        ReaderControlItem.FOCUS -> stringResource(UiR.string.reader_control_focus_mode)
        ReaderControlItem.HEADINGS -> stringResource(UiR.string.reader_control_headings)
    }

internal enum class ReaderControlPlacement { TOP, BOTTOM, MENU, HIDDEN }

internal fun resolveControlPlacement(
    controlId: String,
    settings: ReaderSettings,
): ReaderControlPlacement =
    when {
        controlId in settings.readerHiddenControls -> ReaderControlPlacement.HIDDEN
        controlId in settings.readerTopBarItems -> ReaderControlPlacement.TOP
        controlId in settings.readerBottomBarItems -> ReaderControlPlacement.BOTTOM
        else -> ReaderControlPlacement.MENU
    }

internal fun applyControlPlacement(
    settings: ReaderSettings,
    controlId: String,
    placement: ReaderControlPlacement,
): ReaderSettings = moveControlTo(settings, controlId, placement, targetIndex = null)

internal fun resolveHiddenControls(
    settings: ReaderSettings,
    isTextBook: Boolean,
): List<ReaderControlItem> =
    ReaderControlItem.entries.filter {
        it.id in settings.readerHiddenControls && (!it.textBookOnly || isTextBook)
    }

internal fun resolveMenuOnlyControls(
    settings: ReaderSettings,
    isTextBook: Boolean,
): List<ReaderControlItem> {
    val placed = (settings.readerTopBarItems + settings.readerBottomBarItems).toSet()
    val available =
        ReaderControlItem.entries.filter {
            it.id !in settings.readerHiddenControls && (!it.textBookOnly || isTextBook) && it.id !in placed
        }
    val byId = available.associateBy { it.id }
    val ordered = settings.readerMenuOrder.mapNotNull { byId[it] }.distinct()
    val orderedSet = ordered.toSet()
    return ordered + available.filter { it !in orderedSet }
}

internal fun resolveOverflowControls(
    settings: ReaderSettings,
    isTextBook: Boolean,
): List<ReaderControlItem> {
    val menuItems = resolveMenuOnlyControls(settings, isTextBook)
    if (settings.showReaderBottomTabBar) return menuItems
    val foldedBottom =
        settings.readerBottomBarItems
            .mapNotNull(ReaderControlItem::fromId)
            .filter { it.id !in settings.readerHiddenControls && (!it.textBookOnly || isTextBook) }
            .distinct()
    val foldedSet = foldedBottom.toSet()
    return foldedBottom + menuItems.filter { it !in foldedSet }
}

internal fun moveControlTo(
    settings: ReaderSettings,
    controlId: String,
    target: ReaderControlPlacement,
    targetIndex: Int? = null,
): ReaderSettings {
    val allIds = ReaderControlItem.entries.map { it.id }
    if (controlId !in allIds) return settings
    val cleanTop = settings.readerTopBarItems.filterNot { it == controlId }.distinct()
    val cleanBottom = settings.readerBottomBarItems.filterNot { it == controlId }.distinct()
    val cleanHidden = settings.readerHiddenControls - controlId
    val placed = (cleanTop + cleanBottom + cleanHidden).toSet()
    val currentMenuIds =
        buildList {
            for (id in settings.readerMenuOrder) {
                if (id != controlId && id !in placed && id in allIds && id !in this) add(id)
            }
            for (id in allIds) {
                if (id != controlId && id !in placed && id !in this) add(id)
            }
        }

    fun insertAt(
        list: List<String>,
        item: String,
        index: Int?,
    ): List<String> {
        val mut = list.toMutableList()
        val safeIdx = (index ?: mut.size).coerceIn(0, mut.size)
        mut.add(safeIdx, item)
        return mut
    }

    return when (target) {
        ReaderControlPlacement.TOP ->
            settings.copy(
                readerTopBarItems = insertAt(cleanTop, controlId, targetIndex),
                readerBottomBarItems = cleanBottom,
                readerMenuOrder = currentMenuIds,
                readerHiddenControls = cleanHidden,
            )
        ReaderControlPlacement.BOTTOM ->
            settings.copy(
                readerTopBarItems = cleanTop,
                readerBottomBarItems = insertAt(cleanBottom, controlId, targetIndex),
                readerMenuOrder = currentMenuIds,
                readerHiddenControls = cleanHidden,
            )
        ReaderControlPlacement.MENU ->
            settings.copy(
                readerTopBarItems = cleanTop,
                readerBottomBarItems = cleanBottom,
                readerMenuOrder = insertAt(currentMenuIds, controlId, targetIndex),
                readerHiddenControls = cleanHidden,
            )
        ReaderControlPlacement.HIDDEN ->
            settings.copy(
                readerTopBarItems = cleanTop,
                readerBottomBarItems = cleanBottom,
                readerMenuOrder = currentMenuIds,
                readerHiddenControls = cleanHidden + controlId,
            )
    }
}

@Composable
internal fun ReaderControlIcon(
    item: ReaderControlItem,
    isBookmarked: Boolean,
    tint: Color,
    iconSize: Dp = 20.dp,
) {
    val label = item.localizedLabel()
    when (item) {
        ReaderControlItem.CHAPTERS ->
            Icon(
                imageVector = BalancedChaptersIcon,
                contentDescription = label,
                tint = tint,
                modifier = Modifier.size(iconSize),
            )
        ReaderControlItem.STYLE ->
            Icon(
                imageVector = AppearanceAaIcon,
                contentDescription = label,
                tint = tint,
                modifier = Modifier.size(iconSize),
            )
        ReaderControlItem.LIGHTING ->
            Icon(Lucide.Sun, contentDescription = label, tint = tint, modifier = Modifier.size(iconSize))
        ReaderControlItem.VOICE ->
            Icon(Lucide.Volume2, contentDescription = label, tint = tint, modifier = Modifier.size(iconSize))
        ReaderControlItem.SEARCH ->
            Icon(Lucide.Search, contentDescription = label, tint = tint, modifier = Modifier.size(iconSize))
        ReaderControlItem.LOOKUP ->
            Icon(Lucide.Languages, contentDescription = label, tint = tint, modifier = Modifier.size(iconSize))
        ReaderControlItem.BOOKMARK ->
            Icon(
                imageVector = if (isBookmarked) FilledBookmarkCheckIcon else Lucide.Bookmark,
                contentDescription = label,
                tint = tint,
                modifier = Modifier.size(iconSize),
            )
        ReaderControlItem.COLLECTIONS ->
            Icon(Lucide.FolderPlus, contentDescription = label, tint = tint, modifier = Modifier.size(iconSize))
        ReaderControlItem.AUTO_SCROLL ->
            Icon(Lucide.ChevronsDown, contentDescription = label, tint = tint, modifier = Modifier.size(iconSize))
        ReaderControlItem.FOCUS ->
            Icon(Lucide.Focus, contentDescription = label, tint = tint, modifier = Modifier.size(iconSize))
        ReaderControlItem.HEADINGS ->
            Icon(Lucide.Heading, contentDescription = label, tint = tint, modifier = Modifier.size(iconSize))
    }
}

/** Optical-weight-balanced `Aa` icon (slightly thinner stroke than 2f so it doesn't overpower outline icons). */
private val AppearanceAaIcon: ImageVector by lazy {
    ImageVector
        .Builder(
            name = "AppearanceAa",
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f,
        ).path(
            stroke = SolidColor(Color.Black),
            strokeLineWidth = 1.75f,
            strokeLineCap = StrokeCap.Round,
            strokeLineJoin = StrokeJoin.Round,
        ) {
            // Capital A (left)
            moveTo(4f, 17f)
            lineTo(8f, 7.2f)
            lineTo(12f, 17f)
            moveTo(5.5f, 13.7f)
            lineTo(10.5f, 13.7f)
            // Lowercase a (right)
            moveTo(19.8f, 17f)
            lineTo(19.8f, 12.4f)
            curveTo(19.8f, 10.9f, 18.7f, 10.0f, 17.2f, 10.0f)
            curveTo(16.2f, 10.0f, 15.5f, 10.3f, 15.0f, 10.8f)
            moveTo(19.8f, 13.3f)
            lineTo(16.8f, 13.3f)
            curveTo(15.3f, 13.3f, 14.5f, 14.1f, 14.5f, 15.2f)
            curveTo(14.5f, 16.3f, 15.3f, 17.1f, 16.7f, 17.1f)
            curveTo(18.1f, 17.1f, 19.3f, 16.3f, 19.8f, 15.1f)
        }.build()
}

/** Compact, optically balanced chapter-list icon matching the visual footprint of neighboring toolbar icons. */
private val BalancedChaptersIcon: ImageVector by lazy {
    ImageVector
        .Builder(
            name = "BalancedChapters",
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f,
        ).path(
            stroke = SolidColor(Color.Black),
            strokeLineWidth = 2f,
            strokeLineCap = StrokeCap.Round,
            strokeLineJoin = StrokeJoin.Round,
        ) {
            moveTo(8.5f, 7f)
            lineTo(19f, 7f)
            moveTo(8.5f, 12f)
            lineTo(19f, 12f)
            moveTo(8.5f, 17f)
            lineTo(19f, 17f)
            moveTo(5f, 7f)
            lineTo(5.01f, 7f)
            moveTo(5f, 12f)
            lineTo(5.01f, 12f)
            moveTo(5f, 17f)
            lineTo(5.01f, 17f)
        }.build()
}

/** Custom solid filled bookmark with a clean checkmark cutout (Lucide only provides outline icons). */
private val FilledBookmarkCheckIcon: ImageVector by lazy {
    ImageVector
        .Builder(
            name = "FilledBookmarkCheck",
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f,
        ).path(
            fill = SolidColor(Color.Black),
            pathFillType = PathFillType.EvenOdd,
            strokeLineCap = StrokeCap.Round,
            strokeLineJoin = StrokeJoin.Round,
        ) {
            // Outer bookmark silhouette
            moveTo(19f, 21f)
            lineTo(12f, 17f)
            lineTo(5f, 21f)
            lineTo(5f, 5f)
            arcTo(2f, 2f, 0f, false, true, 7f, 3f)
            lineTo(17f, 3f)
            arcTo(2f, 2f, 0f, false, true, 19f, 5f)
            close()
            // Inner checkmark cutout (closed polygon carved out via EvenOdd)
            moveTo(10.8f, 13.7f)
            lineTo(8.1f, 11.0f)
            lineTo(9.3f, 9.8f)
            lineTo(10.8f, 11.3f)
            lineTo(14.7f, 7.4f)
            lineTo(15.9f, 8.6f)
            close()
        }.build()
}

/**
 * Floating Quiet Reader popover card used when launching Contents, Appearance, or Read Aloud
 * from the Top Bar or from the ⋯ Overflow Menu (such as when the bottom tab bar is hidden).
 */
@Composable
internal fun ReaderPopoverPanel(
    title: String,
    chrome: QuietChromeTokens,
    maxHeight: Dp,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    surfaceAlpha: Float? = null,
    blurRadius: Dp = 22.dp,
    surfaceAlphaMultiplier: Float = 1f,
    chromeAlpha: Float = 1f,
    liquidGlass: Boolean = false,
    backdropDimAlpha: Float = 0f,
    cornerRadius: Dp = 22.dp,
    shadowElevation: Dp = 18.dp,
    sheenStrength: Float = 1f,
    isTextOverlay: Boolean = true,
    content: @Composable () -> Unit,
) {
    val glassEnabled = LocalQuietGlassEnabled.current
    val policy = LocalQuietGlassRuntimePolicy.current ?: rememberQuietGlassRuntimePolicy()
    val enterProgress = remember { Animatable(if (policy.reduceMotion) 1f else 0f) }
    LaunchedEffect(policy.reduceMotion) {
        if (policy.reduceMotion) {
            enterProgress.snapTo(1f)
        } else {
            enterProgress.animateTo(
                targetValue = 1f,
                animationSpec =
                    spring(
                        dampingRatio = QUIET_MODAL_SPRING_DAMPING,
                        stiffness = QUIET_MODAL_SPRING_STIFFNESS,
                    ),
            )
        }
    }
    val bgAlphaScale = surfaceAlphaMultiplier.coerceIn(0f, 1f)
    val effectiveSurfaceColor =
        if (surfaceAlpha != null) chrome.surface.copy(alpha = surfaceAlpha) else chrome.surface
    QuietGlassSurface(
        chrome = chrome,
        modifier =
            modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 24.dp)
                .heightIn(min = 240.dp, max = maxHeight)
                .graphicsLayer {
                    val raw = enterProgress.value
                    alpha = (raw / 0.55f).coerceIn(0f, 1f)
                    val s = 0.86f + 0.14f * raw
                    scaleX = s
                    scaleY = s
                }.clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                ) {},
        shape = RoundedCornerShape(cornerRadius),
        color = effectiveSurfaceColor,
        contentColor = chrome.ink,
        border = BorderStroke(1.dp, chrome.border),
        tonalElevation = 0.dp,
        shadowElevation = shadowElevation,
        tier = QuietGlassTier.POPUP,
        lightAlpha = surfaceAlpha ?: 0.72f,
        darkAlpha = surfaceAlpha ?: 0.68f,
        blurRadius = blurRadius,
        sheenStrength = sheenStrength,
        surfaceAlphaMultiplier = bgAlphaScale,
        liquidGlass = liquidGlass,
        backdropDimAlpha = backdropDimAlpha,
        isTextOverlay = isTextOverlay,
        useThemeAppearance = true,
    ) {
        val adaptiveInk = LocalQuietGlassContentColor.current
        val headerInk = adaptiveInk ?: chrome.ink
        val headerInkMuted = adaptiveInk?.copy(alpha = 0.72f) ?: chrome.inkMuted
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .graphicsLayer { alpha = chromeAlpha }
                        .padding(start = 18.dp, end = 8.dp, top = 10.dp, bottom = 6.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = headerInk,
                )
                IconButton(onClick = onDismiss) {
                    Icon(
                        Lucide.X,
                        contentDescription = stringResource(UiR.string.action_close),
                        tint = headerInkMuted,
                        modifier = Modifier.size(19.dp),
                    )
                }
            }
            HorizontalDivider(
                thickness = 1.dp,
                color = chrome.borderSubtle,
                modifier = Modifier.graphicsLayer { alpha = chromeAlpha },
            )
            Box(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .weight(1f, fill = false)
                        .then(
                            if (glassEnabled || surfaceAlpha != null) {
                                Modifier
                            } else {
                                Modifier.background(chrome.surface.copy(alpha = chrome.surface.alpha * bgAlphaScale))
                            },
                        ).padding(bottom = 12.dp),
            ) {
                content()
            }
        }
    }
}

/** Modal Quiet Reader customizer with two tabs: Reader Layout and Reader Gestures. */
@Composable
internal fun CustomizeReaderControlsDialog(
    settings: ReaderSettings,
    chrome: QuietChromeTokens,
    isTextBook: Boolean,
    onUpdateSettings: ((ReaderSettings) -> ReaderSettings) -> Unit,
    onDismiss: () -> Unit,
    onOpenGestureStudio: () -> Unit = {},
) {
    val windowHeightPx = LocalWindowInfo.current.containerSize.height
    val dialogMaxHeight =
        with(LocalDensity.current) {
            (windowHeightPx.toDp() * 0.86f).coerceIn(420.dp, 760.dp)
        }
    QuietModalDialog(
        onDismissRequest = onDismiss,
        chrome = chrome,
        role = QuietMaterialRole.MODAL_DIALOG,
        shape = RoundedCornerShape(24.dp),
        maxHeight = dialogMaxHeight,
    ) {
        val chrome = chrome.adaptedForQuietGlass()
        var selectedTab by rememberSaveable { mutableIntStateOf(0) }
        val gesturePagerState =
            rememberPagerState(
                initialPage = if (settings.readingMode == ReadingMode.CONTINUOUS_VERTICAL) 1 else 0,
                pageCount = { 2 },
            )
        Column(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .height(dialogMaxHeight)
                    .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = stringResource(UiR.string.reader_customize_reader),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = chrome.ink,
                )
                IconButton(onClick = onDismiss) {
                    Icon(
                        Lucide.X,
                        contentDescription = stringResource(UiR.string.action_close),
                        tint = chrome.inkMuted,
                        modifier = Modifier.size(19.dp),
                    )
                }
            }

            QuietUnderlineTabs(
                labels =
                    listOf(
                        stringResource(UiR.string.reader_customize_tab_layout),
                        stringResource(UiR.string.reader_customize_tab_gestures),
                    ),
                selectedIndex = selectedTab,
                onSelect = { selectedTab = it },
                chrome = chrome,
            )

            Box(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .weight(1f),
            ) {
                if (selectedTab == 0) {
                    Column(
                        modifier =
                            Modifier
                                .fillMaxSize()
                                .verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        ReaderLayoutSettingsContent(
                            settings = settings,
                            chrome = chrome,
                            isTextBook = isTextBook,
                            onUpdateSettings = onUpdateSettings,
                            onOpenGestureStudio = onOpenGestureStudio,
                            showGestureStudioShortcut = false,
                        )
                    }
                } else {
                    GestureStudioContent(
                        settings = settings,
                        chrome = chrome,
                        onUpdateSettings = onUpdateSettings,
                        pagerState = gesturePagerState,
                        horizontalPadding = 0.dp,
                        modifier = Modifier.fillMaxSize(),
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TextButton(
                    onClick = {
                        onUpdateSettings { current ->
                            if (selectedTab == 0) {
                                current.withResetReaderLayoutDefaults()
                            } else {
                                current.withResetGestureDefaults(gesturePagerState.currentPage == 1)
                            }
                        }
                    },
                ) {
                    Text(stringResource(UiR.string.reader_layout_reset_defaults), color = chrome.inkMuted)
                }
                Spacer(Modifier.weight(1f))
                TextButton(onClick = onDismiss) {
                    Text(
                        stringResource(UiR.string.action_done),
                        color = chrome.accent,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
            }
        }
    }
}
