package com.linleon.reader.feature.reader.text

import android.content.ClipData
import android.util.Log
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.contextmenu.data.TextContextMenuItem
import androidx.compose.foundation.text.contextmenu.data.TextContextMenuKeys
import androidx.compose.foundation.text.contextmenu.data.TextContextMenuSession
import androidx.compose.foundation.text.contextmenu.provider.LocalTextContextMenuToolbarProvider
import androidx.compose.foundation.text.contextmenu.provider.TextContextMenuDataProvider
import androidx.compose.foundation.text.contextmenu.provider.TextContextMenuProvider
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.text.selection.SelectionState
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.Clipboard
import androidx.compose.ui.platform.ClipboardManager
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties
import androidx.compose.ui.zIndex
import com.composables.icons.lucide.BookOpen
import com.composables.icons.lucide.BookmarkPlus
import com.composables.icons.lucide.Copy
import com.composables.icons.lucide.Highlighter
import com.composables.icons.lucide.Languages
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Pencil
import com.composables.icons.lucide.Replace
import com.composables.icons.lucide.Underline
import com.linleon.reader.core.ui.components.LocalQuietGlassConfig
import com.linleon.reader.core.ui.components.LocalQuietGlassEnabled
import com.linleon.reader.core.ui.components.LocalQuietGlassLiquid
import com.linleon.reader.core.ui.components.LocalQuietGlassRuntimePolicy
import com.linleon.reader.core.ui.components.captureQuietGlassLensBackdrop
import com.linleon.reader.core.ui.components.quietGlassBackground
import com.linleon.reader.core.ui.components.quietLiquidGlassActiveLens
import com.linleon.reader.core.ui.components.quietLiquidGlassLensBackdropPanel
import com.linleon.reader.core.ui.components.quietLiquidPopupBorder
import com.linleon.reader.core.ui.components.quietLiquidPopupSheen
import com.linleon.reader.core.ui.components.rememberQuietGlassLensBackdrop
import com.linleon.reader.core.ui.components.rememberQuietGlassRuntimePolicy
import com.linleon.reader.core.ui.theme.LocalReaderIsDark
import com.linleon.reader.feature.reader.lookup.ExternalDictionaryApps
import com.linleon.reader.feature.reader.lookup.ExternalDictionarySurface
import com.linleon.reader.model.ExternalDictionaryPlacement
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume
import kotlin.math.roundToInt
import com.linleon.reader.core.ui.R as UiR

/**
 * Wraps selectable reader prose with Android/Compose's native in-place selection handles
 * (two draggable cursors) and a custom floating toolbar popup positioned directly above
 * the selected range — automatically flipping below when there isn't room at the top.
 *
 * Implements the public [TextContextMenuProvider] API and captures the exact selected text
 * for Define / Highlight / Underline via a transient [Clipboard] wrapper without overwriting
 * the user's real system clipboard.
 */
@Composable
internal fun ReaderSelectionHost(
    surfaceColor: Color,
    inkColor: Color,
    borderColor: Color,
    accentColor: Color,
    enabled: Boolean,
    onToolbarVisibleChanged: (Boolean) -> Unit,
    onDefine: (String) -> Unit,
    onHighlight: (String) -> Unit,
    onUnderline: (String) -> Unit,
    onNote: (String) -> Unit = {},
    onReplacePhrase: ((String) -> Unit)? = null,
    onMarkAsChapter: ((String) -> Unit)? = null,
    dismissSelection: Boolean = false,
    isSelectionHighlighted: (String) -> Boolean = { false },
    isSelectionUnderlined: (String) -> Boolean = { false },
    pinnedExternalAppIds: Set<String> = emptySet(),
    externalAppsConfigured: Boolean = false,
    externalAppPlacements: Map<String, ExternalDictionaryPlacement> = emptyMap(),
    content: @Composable () -> Unit,
) {
    if (!enabled) {
        content()
        return
    }
    val context = LocalContext.current
    val realClipboard = LocalClipboard.current

    @Suppress("DEPRECATION")
    val realClipboardManager = LocalClipboardManager.current
    val density = LocalDensity.current
    val latestOnVisible by rememberUpdatedState(onToolbarVisibleChanged)
    val latestOnDefine by rememberUpdatedState(onDefine)
    val latestOnHighlight by rememberUpdatedState(onHighlight)
    val latestOnUnderline by rememberUpdatedState(onUnderline)
    val latestOnNote by rememberUpdatedState(onNote)
    val latestOnReplacePhrase by rememberUpdatedState(onReplacePhrase)
    val latestOnMarkAsChapter by rememberUpdatedState(onMarkAsChapter)
    val latestIsSelectionHighlighted by rememberUpdatedState(isSelectionHighlighted)
    val latestIsSelectionUnderlined by rememberUpdatedState(isSelectionUnderlined)
    val captureHolder = remember { CaptureCallbackHolder() }
    val selectionState = remember { SelectionState() }
    val scope = rememberCoroutineScope()
    val installedExternalApps =
        remember(context) {
            ExternalDictionaryApps.queryInstalled(context)
        }
    val visibleExternalApps =
        remember(installedExternalApps, pinnedExternalAppIds, externalAppsConfigured, externalAppPlacements) {
            ExternalDictionaryApps.resolveVisibleApps(
                installed = installedExternalApps,
                pinnedIds = pinnedExternalAppIds,
                hasConfiguredPinned = externalAppsConfigured,
                placements = externalAppPlacements,
                surface = ExternalDictionarySurface.POPUP,
            )
        }
    var anchorCoords by remember { mutableStateOf<LayoutCoordinates?>(null) }
    var activeMenu by remember { mutableStateOf<ActiveSelectionMenu?>(null) }
    val latestHasActiveMenu by rememberUpdatedState(activeMenu != null)
    val liveSelectedText = formatSelectedTexts(selectionState.selectedTexts)

    LaunchedEffect(dismissSelection) {
        if (dismissSelection) {
            selectionState.clear()
            activeMenu?.session?.close()
            activeMenu = null
        }
    }

    DisposableEffect(Unit) {
        onDispose { captureHolder.clear() }
    }

    fun extractText(clipEntry: ClipEntry?): String {
        val item = clipEntry?.clipData?.takeIf { it.itemCount > 0 }?.getItemAt(0) ?: return ""
        val raw = item.text ?: runCatching { item.coerceToText(context) }.getOrNull()
        return raw?.toString().orEmpty().trim()
    }

    val capturingClipboard =
        remember(realClipboard, captureHolder, context) {
            object : Clipboard by realClipboard {
                override suspend fun setClipEntry(clipEntry: ClipEntry?) {
                    val cb = captureHolder.consumeIfFresh()
                    Log.d(TAG, "setClipEntry called hasPending=${cb != null}")
                    if (cb != null) {
                        val extracted = extractText(clipEntry)
                        Log.d(TAG, "setClipEntry extracted len=${extracted.length}")
                        if (extracted.isNotEmpty()) {
                            cb(extracted)
                        }
                    } else {
                        realClipboard.setClipEntry(clipEntry)
                    }
                }
            }
        }

    @Suppress("DEPRECATION")
    val capturingClipboardManager =
        remember(realClipboardManager, captureHolder, context) {
            object : ClipboardManager by realClipboardManager {
                override fun setText(annotatedString: AnnotatedString) {
                    val cb = captureHolder.consumeIfFresh()
                    Log.d(TAG, "setText called hasPending=${cb != null}")
                    if (cb != null) {
                        val extracted = annotatedString.text.trim()
                        Log.d(TAG, "setText extracted len=${extracted.length}")
                        if (extracted.isNotEmpty()) {
                            cb(extracted)
                        }
                    } else {
                        realClipboardManager.setText(annotatedString)
                    }
                }

                override fun setClip(clipEntry: ClipEntry?) {
                    val cb = captureHolder.consumeIfFresh()
                    Log.d(TAG, "setClip called hasPending=${cb != null}")
                    if (cb != null) {
                        val extracted = extractText(clipEntry)
                        Log.d(TAG, "setClip extracted len=${extracted.length}")
                        if (extracted.isNotEmpty()) {
                            cb(extracted)
                        }
                    } else {
                        realClipboardManager.setClip(clipEntry)
                    }
                }
            }
        }

    val contextMenuProvider =
        remember {
            object : TextContextMenuProvider {
                override suspend fun showTextContextMenu(dataProvider: TextContextMenuDataProvider) {
                    val coords = anchorCoords ?: return
                    suspendCancellableCoroutine { cont ->
                        val session =
                            object : TextContextMenuSession {
                                override fun close() {
                                    activeMenu = null
                                    if (cont.isActive) cont.resume(Unit)
                                }
                            }
                        activeMenu = ActiveSelectionMenu(session, dataProvider, coords)
                        cont.invokeOnCancellation {
                            activeMenu = null
                        }
                    }
                }
            }
        }

    val viewConfig = LocalViewConfiguration.current
    @Suppress("DEPRECATION")
    CompositionLocalProvider(
        LocalClipboard provides capturingClipboard,
        LocalClipboardManager provides capturingClipboardManager,
        LocalTextContextMenuToolbarProvider provides contextMenuProvider,
    ) {
        Box(
            modifier =
                Modifier
                    .onGloballyPositioned { anchorCoords = it }
                    .pointerInput(viewConfig) {
                        var lastQuickTapUpMs = 0L
                        var lastQuickTapPos = Offset.Zero
                        val doubleTapSlop = viewConfig.touchSlop * 4f
                        val doubleTapWindowMs = viewConfig.doubleTapTimeoutMillis + 60L
                        awaitEachGesture {
                            val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                            if (latestHasActiveMenu) {
                                lastQuickTapUpMs = 0L
                                return@awaitEachGesture
                            }
                            val now = System.currentTimeMillis()
                            val isDoubleTap =
                                lastQuickTapUpMs > 0L &&
                                    (now - lastQuickTapUpMs) <= doubleTapWindowMs &&
                                    (down.position - lastQuickTapPos).getDistance() <= doubleTapSlop
                            if (isDoubleTap) {
                                // Consume second tap so SelectionContainer only triggers on long-press, not double-tap.
                                down.consume()
                                lastQuickTapUpMs = 0L
                                while (true) {
                                    val event = awaitPointerEvent(pass = PointerEventPass.Initial)
                                    event.changes.forEach { it.consume() }
                                    if (event.changes.none { it.pressed }) break
                                }
                                return@awaitEachGesture
                            }
                            val downTime = now
                            val touchSlop = viewConfig.touchSlop
                            val touchSlopSq = touchSlop * touchSlop
                            var exceededSlop = false
                            var multiTouch = false
                            while (true) {
                                val event = awaitPointerEvent(pass = PointerEventPass.Initial)
                                val changes = event.changes
                                var pressedCount = 0
                                for (i in changes.indices) {
                                    val c = changes[i]
                                    if (c.pressed) pressedCount++
                                    if (!exceededSlop && c.id == down.id) {
                                        val dx = c.position.x - down.position.x
                                        val dy = c.position.y - down.position.y
                                        if (dx * dx + dy * dy >= touchSlopSq) {
                                            exceededSlop = true
                                        }
                                    }
                                }
                                if (pressedCount > 1) multiTouch = true
                                if (pressedCount == 0) {
                                    val upTime = System.currentTimeMillis()
                                    if (!multiTouch && !exceededSlop && (upTime - downTime) < 280L) {
                                        lastQuickTapUpMs = upTime
                                        lastQuickTapPos = down.position
                                    } else {
                                        lastQuickTapUpMs = 0L
                                    }
                                    break
                                }
                            }
                        }
                    },
        ) {
            val glassEnabled = LocalQuietGlassEnabled.current
            val isLiquid = glassEnabled && LocalQuietGlassLiquid.current
            val styleConfig = LocalQuietGlassConfig.current
            val glassPolicy = LocalQuietGlassRuntimePolicy.current ?: rememberQuietGlassRuntimePolicy()
            val isDark = LocalReaderIsDark.current
            val useInWindowLiquid = isLiquid && glassPolicy.allowLiveRefraction
            val selectionBackdrop = rememberQuietGlassLensBackdrop()
            var hostSize by remember { mutableStateOf(IntSize.Zero) }
            var hostOriginInWindow by remember { mutableStateOf(Offset.Zero) }

            Box(
                modifier =
                    Modifier
                        .fillMaxSize()
                        .onGloballyPositioned { coords ->
                            hostSize = coords.size
                            hostOriginInWindow = coords.positionInWindow()
                        }.captureQuietGlassLensBackdrop(selectionBackdrop, enabled = useInWindowLiquid && activeMenu != null),
            ) {
                SelectionContainer(state = selectionState) {
                    content()
                }
            }

            activeMenu?.let { menu ->
                DisposableEffect(menu.session) {
                    latestOnVisible(true)
                    onDispose {
                        // Do NOT clear captureHolder here: copy.onClick(menu.session) dispatches
                        // Clipboard.setClipEntry asynchronously on a coroutine, which often runs
                        // after menu.session.close() recomposes and disposes this effect.
                        latestOnVisible(false)
                    }
                }

                val positionProvider =
                    remember(menu, density) {
                        SelectionPopupPositionProvider(
                            dataProvider = menu.dataProvider,
                            anchorCoords = menu.anchorCoords,
                            gapAbovePx = with(density) { GAP_ABOVE_DP.dp.toPx() },
                            gapBelowPx = with(density) { GAP_BELOW_DP.dp.toPx() },
                            topMarginPx = with(density) { TOP_MARGIN_DP.dp.toPx() },
                            sideMarginPx = with(density) { SIDE_MARGIN_DP.dp.toPx() },
                        )
                    }

                val copyLabel = stringResource(android.R.string.copy)
                var lastNonEmptySelected by remember(menu) { mutableStateOf(liveSelectedText) }
                SideEffect {
                    if (liveSelectedText.isNotEmpty()) {
                        lastNonEmptySelected = liveSelectedText
                    }
                }

                fun componentSummary(): String =
                    runCatching {
                        menu.dataProvider
                            .data()
                            .components
                            .joinToString { comp ->
                                val label = (comp as? TextContextMenuItem)?.label
                                "${comp::class.simpleName}(key=${comp.key},label=$label)"
                            }
                    }.getOrElse { "err=${it::class.simpleName}" }

                fun findCopyItem(): TextContextMenuItem? {
                    val items =
                        menu.dataProvider
                            .data()
                            .components
                            .filterIsInstance<TextContextMenuItem>()
                    return items.firstOrNull { it.key == TextContextMenuKeys.CopyKey }
                        ?: items.firstOrNull {
                            it.label.equals(copyLabel, ignoreCase = true) ||
                                it.label.equals("Copy", ignoreCase = true)
                        }
                }

                val cachedCopyItem = remember(menu) { findCopyItem() }
                val copyItem = findCopyItem() ?: cachedCopyItem
                val resolvedSelectedText = liveSelectedText.ifEmpty { lastNonEmptySelected }

                DisposableEffect(menu.session) {
                    Log.d(
                        TAG,
                        "menuOpen selLen=${resolvedSelectedText.length} copyFound=${copyItem != null} " +
                            "components=[${componentSummary()}]",
                    )
                    onDispose {}
                }

                fun captureAndRun(action: (String) -> Unit) {
                    val selected = liveSelectedText.ifEmpty { lastNonEmptySelected }
                    if (selected.isNotEmpty()) {
                        Log.d(TAG, "captureAndRun via SelectionState len=${selected.length}")
                        action(selected)
                        selectionState.clear()
                        menu.session.close()
                        return
                    }
                    val copy = findCopyItem() ?: cachedCopyItem
                    Log.d(
                        TAG,
                        "captureAndRun emptySelection fallback copyFound=${copy != null} " +
                            "components=[${componentSummary()}]",
                    )
                    if (copy != null) {
                        captureHolder.setPending(action)
                        copy.onClick(menu.session)
                    }
                    menu.session.close()
                }

                val alreadyHighlighted =
                    resolvedSelectedText.isNotEmpty() && latestIsSelectionHighlighted(resolvedSelectedText)
                val alreadyUnderlined =
                    resolvedSelectedText.isNotEmpty() && latestIsSelectionUnderlined(resolvedSelectedText)
                val pillShape = RoundedCornerShape(999.dp)
                val toolbarContent: @Composable () -> Unit = {
                    Row(
                        modifier =
                            Modifier
                                .horizontalScroll(rememberScrollState())
                                .padding(horizontal = 6.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        visibleExternalApps.forEach { app ->
                            val appIcon =
                                remember(app.id) {
                                    ExternalDictionaryApps.loadAppIcon(context, app, sizePx = 64)
                                }
                            SelectionActionPill(
                                icon = Lucide.BookOpen,
                                appIcon = appIcon,
                                label = app.label,
                                tint = accentColor,
                                isDark = isDark,
                                isLiquid = isLiquid,
                                onClick = {
                                    captureAndRun { selected ->
                                        ExternalDictionaryApps.launchApp(context, app, selected)
                                    }
                                },
                            )
                        }
                        SelectionActionPill(
                            icon = Lucide.Languages,
                            label = stringResource(UiR.string.annotation_define),
                            tint = accentColor,
                            isDark = isDark,
                            isLiquid = isLiquid,
                            onClick = { captureAndRun(latestOnDefine) },
                        )
                        VerticalDivider(
                            modifier = Modifier.height(18.dp),
                            color = borderColor,
                        )
                        SelectionActionPill(
                            icon = Lucide.Highlighter,
                            label =
                                stringResource(
                                    if (alreadyHighlighted) {
                                        UiR.string.annotation_remove_highlight
                                    } else {
                                        UiR.string.annotation_highlight
                                    },
                                ),
                            tint = if (alreadyHighlighted) accentColor else inkColor,
                            isDark = isDark,
                            isLiquid = isLiquid,
                            onClick = { captureAndRun(latestOnHighlight) },
                        )
                        SelectionActionPill(
                            icon = Lucide.Underline,
                            label =
                                stringResource(
                                    if (alreadyUnderlined) {
                                        UiR.string.annotation_remove_underline
                                    } else {
                                        UiR.string.annotation_underline
                                    },
                                ),
                            tint = if (alreadyUnderlined) accentColor else inkColor,
                            isDark = isDark,
                            isLiquid = isLiquid,
                            onClick = { captureAndRun(latestOnUnderline) },
                        )
                        SelectionActionPill(
                            icon = Lucide.Pencil,
                            label = stringResource(UiR.string.annotation_note),
                            tint = accentColor,
                            isDark = isDark,
                            isLiquid = isLiquid,
                            onClick = { captureAndRun(latestOnNote) },
                        )
                        latestOnReplacePhrase?.let { replaceCb ->
                            SelectionActionPill(
                                icon = Lucide.Replace,
                                label = stringResource(UiR.string.txt_selection_replace_phrase),
                                tint = inkColor,
                                isDark = isDark,
                                isLiquid = isLiquid,
                                onClick = { captureAndRun(replaceCb) },
                            )
                        }
                        latestOnMarkAsChapter?.let { markCb ->
                            SelectionActionPill(
                                icon = Lucide.BookmarkPlus,
                                label = stringResource(UiR.string.txt_toc_action_mark_chapter),
                                tint = inkColor,
                                isDark = isDark,
                                isLiquid = isLiquid,
                                onClick = { captureAndRun(markCb) },
                            )
                        }
                        if (copyItem != null || resolvedSelectedText.isNotEmpty()) {
                            VerticalDivider(
                                modifier = Modifier.height(18.dp),
                                color = borderColor,
                            )
                            SelectionActionPill(
                                icon = Lucide.Copy,
                                label = stringResource(UiR.string.action_copy),
                                tint = inkColor,
                                isDark = isDark,
                                isLiquid = isLiquid,
                                onClick = {
                                    captureHolder.clear()
                                    val selected = liveSelectedText.ifEmpty { lastNonEmptySelected }
                                    if (selected.isNotEmpty()) {
                                        scope.launch {
                                            realClipboard.setClipEntry(
                                                ClipEntry(ClipData.newPlainText(null, selected)),
                                            )
                                        }
                                        selectionState.clear()
                                    } else if (copyItem != null) {
                                        copyItem.onClick(menu.session)
                                    }
                                    menu.session.close()
                                },
                            )
                        }
                    }
                }

                if (useInWindowLiquid && hostSize.width > 0 && hostSize.height > 0) {
                    var pillSize by remember(menu) { mutableStateOf(IntSize.Zero) }
                    val windowPos =
                        positionProvider.calculatePosition(
                            anchorBounds = IntRect(0, 0, hostSize.width, hostSize.height),
                            windowSize =
                                IntSize(
                                    width = hostSize.width + hostOriginInWindow.x.roundToInt(),
                                    height = hostSize.height + hostOriginInWindow.y.roundToInt(),
                                ),
                            layoutDirection = LayoutDirection.Ltr,
                            popupContentSize = pillSize,
                        )
                    val localX =
                        (windowPos.x - hostOriginInWindow.x.roundToInt())
                            .coerceIn(0, (hostSize.width - pillSize.width).coerceAtLeast(0))
                    val localY =
                        (windowPos.y - hostOriginInWindow.y.roundToInt())
                            .coerceIn(0, (hostSize.height - pillSize.height).coerceAtLeast(0))
                    Box(
                        modifier =
                            Modifier
                                .zIndex(10f)
                                .offset { IntOffset(localX, localY) }
                                .onSizeChanged { pillSize = it }
                                .clickable(
                                    interactionSource = remember { MutableInteractionSource() },
                                    indication = null,
                                    onClick = {},
                                ).quietLiquidGlassLensBackdropPanel(
                                    backdrop = selectionBackdrop,
                                    shape = pillShape,
                                    surfaceColor = surfaceColor,
                                    isDark = isDark,
                                ),
                    ) {
                        toolbarContent()
                    }
                } else {
                    Popup(
                        popupPositionProvider = positionProvider,
                        properties = PopupProperties(focusable = false),
                    ) {
                        Box(
                            modifier =
                                Modifier
                                    .quietGlassBackground(
                                        color = surfaceColor,
                                        isDark = isDark,
                                        shape = pillShape,
                                        enabled = glassEnabled,
                                        liquidGlass = isLiquid,
                                        blurRadius = styleConfig.frostedBlurRadiusDp.dp,
                                        border =
                                            quietLiquidPopupBorder(
                                                isDark = isDark,
                                                fallback = borderColor,
                                                enabled = glassEnabled,
                                                isLargeArea = false,
                                            ),
                                        shadowElevation = 10.dp,
                                    ).quietLiquidPopupSheen(
                                        isDark = isDark,
                                        shape = pillShape,
                                        enabled = glassEnabled,
                                    ),
                        ) {
                            toolbarContent()
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SelectionActionPill(
    icon: ImageVector,
    label: String,
    tint: Color,
    isDark: Boolean,
    isLiquid: Boolean,
    onClick: () -> Unit,
    appIcon: ImageBitmap? = null,
) {
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    Row(
        modifier =
            Modifier
                .clickable(
                    interactionSource = interactionSource,
                    indication = null,
                    onClick = onClick,
                ).quietLiquidGlassActiveLens(
                    active = isPressed && isLiquid,
                    shape = CircleShape,
                    isDark = isDark,
                ).padding(horizontal = 9.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        if (appIcon != null) {
            Image(
                bitmap = appIcon,
                contentDescription = label,
                contentScale = ContentScale.Crop,
                modifier = Modifier.size(15.dp).clip(RoundedCornerShape(3.dp)),
            )
        } else {
            Icon(
                imageVector = icon,
                contentDescription = label,
                tint = tint,
                modifier = Modifier.size(14.dp),
            )
        }
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.Medium,
            color = tint,
            maxLines = 1,
        )
    }
}

internal fun formatSelectedTexts(texts: List<AnnotatedString>): String =
    texts
        .mapNotNull { segment -> segment.text.takeIf { it.isNotEmpty() } }
        .joinToString("\n")
        .trim()

private class CaptureCallbackHolder {
    private var pending: ((String) -> Unit)? = null
    private var setAtMs: Long = 0L

    fun setPending(callback: (String) -> Unit) {
        pending = callback
        setAtMs = System.currentTimeMillis()
    }

    fun consumeIfFresh(maxAgeMs: Long = CAPTURE_CALLBACK_TTL_MS): ((String) -> Unit)? {
        val cb = pending ?: return null
        val age = System.currentTimeMillis() - setAtMs
        clear()
        return if (age in 0L..maxAgeMs) cb else null
    }

    fun clear() {
        pending = null
        setAtMs = 0L
    }
}

private const val CAPTURE_CALLBACK_TTL_MS = 2_000L
private const val TAG = "ReaderSelection"

private data class ActiveSelectionMenu(
    val session: TextContextMenuSession,
    val dataProvider: TextContextMenuDataProvider,
    val anchorCoords: LayoutCoordinates,
)

private class SelectionPopupPositionProvider(
    private val dataProvider: TextContextMenuDataProvider,
    private val anchorCoords: LayoutCoordinates,
    private val gapAbovePx: Float,
    private val gapBelowPx: Float,
    private val topMarginPx: Float,
    private val sideMarginPx: Float,
) : PopupPositionProvider {
    override fun calculatePosition(
        anchorBounds: IntRect,
        windowSize: IntSize,
        layoutDirection: LayoutDirection,
        popupContentSize: IntSize,
    ): IntOffset {
        val rect: Rect =
            if (anchorCoords.isAttached) {
                val localBounds = dataProvider.contentBounds(anchorCoords)
                val origin = anchorCoords.localToWindow(Offset.Zero)
                localBounds.translate(origin)
            } else {
                Rect(
                    left = anchorBounds.left.toFloat(),
                    top = anchorBounds.top.toFloat(),
                    right = anchorBounds.right.toFloat(),
                    bottom = anchorBounds.bottom.toFloat(),
                )
            }

        val centerX = (rect.left + rect.right) / 2f
        val maxX = (windowSize.width - popupContentSize.width - sideMarginPx).coerceAtLeast(sideMarginPx)
        val x = (centerX - popupContentSize.width / 2f).coerceIn(sideMarginPx, maxX).roundToInt()

        val aboveY = rect.top - popupContentSize.height - gapAbovePx
        val y =
            if (aboveY >= topMarginPx) {
                aboveY
            } else {
                val belowY = rect.bottom + gapBelowPx
                val maxY = (windowSize.height - popupContentSize.height - sideMarginPx).coerceAtLeast(topMarginPx)
                belowY.coerceIn(topMarginPx, maxY)
            }.roundToInt()

        return IntOffset(x, y)
    }
}

private const val GAP_ABOVE_DP = 10f
private const val GAP_BELOW_DP = 28f
private const val TOP_MARGIN_DP = 24f
private const val SIDE_MARGIN_DP = 10f
