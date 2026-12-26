package com.linleon.reader.feature.reader

import android.util.Base64
import android.view.View
import android.view.ViewGroup
import android.webkit.WebView
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.fragment.app.Fragment
import androidx.fragment.app.FragmentActivity
import androidx.fragment.app.FragmentContainerView
import androidx.fragment.app.commitNow
import com.linleon.reader.core.ui.theme.LocalReaderIsDark
import com.linleon.reader.feature.reader.session.OpenedPublication
import com.linleon.reader.feature.reader.session.ReadiumPublicationSession
import com.linleon.reader.feature.reader.style.EpubChineseScriptBridge
import com.linleon.reader.feature.reader.style.ReaderStyleMapper
import com.linleon.reader.feature.reader.text.ChineseScriptConverter
import com.linleon.reader.model.BookFormat
import com.linleon.reader.model.BookFormat
import com.linleon.reader.model.Bookmark
import com.linleon.reader.model.ChineseScriptMode
import com.linleon.reader.model.CustomFont
import com.linleon.reader.model.EdgeDragAction
import com.linleon.reader.model.GestureResolver
import com.linleon.reader.model.LocatorData
import com.linleon.reader.model.ReaderAction
import com.linleon.reader.model.ReaderSettings
import com.linleon.reader.model.TapGridCell
import com.linleon.reader.model.TtsSentence
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import org.readium.adapter.pdfium.navigator.PdfiumEngineProvider
import org.readium.r2.navigator.DecorableNavigator
import org.readium.r2.navigator.Navigator
import org.readium.r2.navigator.OverflowableNavigator
import org.readium.r2.navigator.SelectableNavigator
import org.readium.r2.navigator.VisualNavigator
import org.readium.r2.navigator.epub.EpubNavigatorFactory
import org.readium.r2.navigator.epub.EpubNavigatorFragment
import org.readium.r2.navigator.input.InputListener
import org.readium.r2.navigator.input.TapEvent
import org.readium.r2.navigator.pdf.PdfNavigatorFactory
import org.readium.r2.navigator.pdf.PdfNavigatorFragment
import org.readium.r2.shared.ExperimentalReadiumApi
import java.io.File
import java.net.URI

/** Imperative bridge allowing parent controls (volume keys, TOC, bookmarks, scrubber) to drive the navigator. */
@OptIn(ExperimentalReadiumApi::class)
class ReaderNavigatorController {
    internal var navigator: Navigator? = null

    fun goForward(animated: Boolean = true) {
        (navigator as? OverflowableNavigator)?.goForward(animated = animated)
    }

    fun goBackward(animated: Boolean = true) {
        (navigator as? OverflowableNavigator)?.goBackward(animated = animated)
    }

    fun goToLocatorJson(
        locatorJson: String,
        animated: Boolean = true,
    ) {
        val target = ReadiumPublicationSession.fromLocatorJson(locatorJson) ?: return
        navigator?.go(target, animated = animated)
    }

    fun goToHref(
        href: String,
        publication: OpenedPublication,
        animated: Boolean = true,
    ) {
        val link =
            publication.publication.readingOrder.firstOrNull { it.href.toString() == href }
                ?: publication.publication.tableOfContents.firstOrNull { it.href.toString() == href }
                ?: return
        navigator?.go(link, animated = animated)
    }
}

@OptIn(ExperimentalReadiumApi::class)
@Composable
fun ReaderNavigatorHost(
    openedPublication: OpenedPublication,
    format: BookFormat,
    initialLocator: LocatorData?,
    settings: ReaderSettings,
    controller: ReaderNavigatorController,
    onLocatorChanged: (LocatorData) -> Unit,
    onToggleOverlay: () -> Unit,
    onBrightnessDelta: (Float) -> Unit,
    modifier: Modifier = Modifier,
    onReaderAction: ((ReaderAction) -> Unit)? = null,
    onEdgeDragDelta: ((EdgeDragAction, Float) -> Unit)? = null,
    isTtsPlayerActive: Boolean = false,
    activeTtsSentence: TtsSentence? = null,
    ttsHighlightHex: String = "#40808080",
    onTtsTapSentence: ((String?, String) -> Unit)? = null,
    ttsDoubleTapToJump: Boolean = true,
    ttsFontScaleMultiplier: Float = 1f,
    onTtsPinchFontScale: ((Float) -> Unit)? = null,
    autoScrollToHighlight: Boolean = true,
    annotations: List<Bookmark> = emptyList(),
    onSelectionLookup: ((String) -> Unit)? = null,
    onAddReadiumAnnotation: ((AnnotationKind, LocatorData, String) -> Unit)? = null,
    onOpenNoteForReadiumSelection: ((LocatorData, String) -> Unit)? = null,
) {
    val context = LocalContext.current
    val activity = context as? FragmentActivity
    val scope = rememberCoroutineScope()
    val containerSize = LocalWindowInfo.current.containerSize
    val isLandscape = containerSize.width > containerSize.height
    val containerId = remember { View.generateViewId() }
    val fragmentTag = remember(openedPublication) { "reader_nav_$containerId" }
    var activeHref by remember(openedPublication) { mutableStateOf<String?>(null) }
    val latestAnimateTurns by rememberUpdatedState(settings.animatePageTurns)
    val latestGestureConfig by rememberUpdatedState(settings.effectiveGestureConfig(settings.readingMode))
    val latestDensity by rememberUpdatedState(LocalDensity.current)
    val latestOnToggleOverlay by rememberUpdatedState(onToggleOverlay)
    val latestOnReaderAction by rememberUpdatedState(onReaderAction)
    val latestOnBrightnessDelta by rememberUpdatedState(onBrightnessDelta)
    val latestOnEdgeDragDelta by rememberUpdatedState(onEdgeDragDelta)
    val latestIsTtsPlayerActive by rememberUpdatedState(isTtsPlayerActive)
    val latestOnTtsTapSentence by rememberUpdatedState(onTtsTapSentence)
    val latestTtsDoubleTapToJump by rememberUpdatedState(ttsDoubleTapToJump)
    val latestOnTtsPinchFontScale by rememberUpdatedState(onTtsPinchFontScale)
    val latestOnSelectionLookup by rememberUpdatedState(onSelectionLookup)
    val latestOnAddReadiumAnnotation by rememberUpdatedState(onAddReadiumAnnotation)
    val latestOnOpenNoteForReadiumSelection by rememberUpdatedState(onOpenNoteForReadiumSelection)
    val latestActiveHref by rememberUpdatedState(activeHref)
    val latestContainerWidth by rememberUpdatedState(containerSize.width)
    val latestContainerHeight by rememberUpdatedState(containerSize.height)
    val pendingTapJob = remember { mutableStateOf<Job?>(null) }
    val lastCenterTapMs = remember { mutableStateOf(0L) }
    val pendingSentenceTapJob = remember { mutableStateOf<Job?>(null) }
    val lastSentenceTapMs = remember { mutableStateOf(0L) }
    val lastSentenceTapText = remember { mutableStateOf<String?>(null) }

    val isSystemDark = LocalReaderIsDark.current
    val epubPreferences =
        remember(settings, isLandscape, isSystemDark) {
            ReaderStyleMapper.toEpubPreferences(settings, isLandscape = isLandscape, systemIsDark = isSystemDark)
        }

    Box(
        modifier =
            modifier
                .fillMaxSize()
                .pointerInput(format) {
                    if (format == BookFormat.PDF) return@pointerInput
                    awaitEachGesture {
                        awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                        var prevPinchDist = -1f
                        while (true) {
                            val event = awaitPointerEvent(pass = PointerEventPass.Initial)
                            val pressed = event.changes.filter { it.pressed }
                            if (latestIsTtsPlayerActive && pressed.size == 2) {
                                val p0 = pressed[0].position
                                val p1 = pressed[1].position
                                val curDist = kotlin.math.hypot(p1.x - p0.x, p1.y - p0.y)
                                if (prevPinchDist > 0f && curDist > 0f) {
                                    val factor = curDist / prevPinchDist
                                    if (kotlin.math.abs(factor - 1f) > 0.008f) {
                                        latestOnTtsPinchFontScale?.invoke(factor)
                                        prevPinchDist = curDist
                                    }
                                } else if (curDist > 0f) {
                                    prevPinchDist = curDist
                                }
                            } else {
                                prevPinchDist = -1f
                            }
                            if (pressed.isEmpty()) break
                        }
                    }
                },
    ) {
        if (activity != null) {
            AndroidView(
                modifier = Modifier.fillMaxSize(),
                factory = { ctx ->
                    FragmentContainerView(ctx).apply { id = containerId }
                },
            )

            DisposableEffect(openedPublication, activity) {
                val initialReadiumLocator = initialLocator?.toJson()?.let(ReadiumPublicationSession::fromLocatorJson)
                val fragment: Fragment =
                    if (format == BookFormat.PDF) {
                        val pdfFactory =
                            PdfNavigatorFactory(
                                publication = openedPublication.publication,
                                pdfEngineProvider = PdfiumEngineProvider(),
                            )
                        pdfFactory
                            .createFragmentFactory(
                                initialLocator = initialReadiumLocator,
                            ).instantiate(
                                activity.classLoader,
                                PdfNavigatorFragment::class.java.name,
                            )
                    } else {
                        val hasSelectionCallbacks =
                            latestOnSelectionLookup != null ||
                                latestOnAddReadiumAnnotation != null ||
                                latestOnOpenNoteForReadiumSelection != null
                        val selectionCallback =
                            if (hasSelectionCallbacks) {
                                EpubSelectionActionModeCallback(
                                    context = activity,
                                    scope = scope,
                                    navigatorProvider = { controller.navigator as? SelectableNavigator },
                                    callbacksProvider = {
                                        EpubSelectionCallbacks(
                                            onDefine = latestOnSelectionLookup,
                                            onHighlight =
                                                latestOnAddReadiumAnnotation?.let { addFn ->
                                                    { locator, text -> addFn(AnnotationKind.HIGHLIGHT, locator, text) }
                                                },
                                            onUnderline =
                                                latestOnAddReadiumAnnotation?.let { addFn ->
                                                    { locator, text -> addFn(AnnotationKind.UNDERLINE, locator, text) }
                                                },
                                            onNote = latestOnOpenNoteForReadiumSelection,
                                        )
                                    },
                                )
                            } else {
                                null
                            }
                        val epubConfig =
                            EpubNavigatorFragment.Configuration(
                                selectionActionModeCallback = selectionCallback,
                            )
                        val epubFactory = EpubNavigatorFactory(openedPublication.publication)
                        epubFactory
                            .createFragmentFactory(
                                initialLocator = initialReadiumLocator,
                                initialPreferences = epubPreferences,
                                configuration = epubConfig,
                            ).instantiate(
                                activity.classLoader,
                                EpubNavigatorFragment::class.java.name,
                            )
                    }

                activity.supportFragmentManager.commitNow(allowStateLoss = true) {
                    replace(containerId, fragment, fragmentTag)
                }
                controller.navigator = fragment as? Navigator

                // Register native Readium InputListener so horizontal swipes, scrolling, and pinch-zoom
                // are handled directly by the navigator without any blocking full-screen Compose overlay.
                val tapListener =
                    object : InputListener {
                        override fun onTap(event: TapEvent): Boolean {
                            val width =
                                fragment.view
                                    ?.width
                                    ?.takeIf { it > 0 }
                                    ?.toFloat()
                                    ?: latestContainerWidth.toFloat().coerceAtLeast(1f)
                            val height =
                                fragment.view
                                    ?.height
                                    ?.takeIf { it > 0 }
                                    ?.toFloat()
                                    ?: latestContainerHeight.toFloat().coerceAtLeast(1f)
                            val cfg = latestGestureConfig
                            val topGuardPx = with(latestDensity) { cfg.topEdgeGuardDp.dp.toPx() }
                            if (topGuardPx > 0f && event.point.y < topGuardPx) {
                                return false
                            }
                            val normalizedX = (event.point.x / width).coerceIn(0f, 1f)
                            val normalizedY = (event.point.y / height).coerceIn(0f, 1f)
                            val cell = GestureResolver.resolveCell(normalizedX, normalizedY, cfg)
                            val action = cfg.tapGrid[cell] ?: ReaderAction.NONE
                            val dispatch: (ReaderAction) -> Unit = { resolved ->
                                val handler = latestOnReaderAction
                                if (handler != null) {
                                    handler(resolved)
                                } else {
                                    when (resolved) {
                                        ReaderAction.PREVIOUS_PAGE -> controller.goBackward(latestAnimateTurns)
                                        ReaderAction.NEXT_PAGE -> controller.goForward(latestAnimateTurns)
                                        ReaderAction.TOGGLE_MENU -> latestOnToggleOverlay()
                                        else -> Unit
                                    }
                                }
                            }
                            val runDefaultTap: () -> Unit = {
                                if (cell == TapGridCell.MIDDLE_CENTER && cfg.doubleTapCenter != ReaderAction.NONE) {
                                    val now = System.currentTimeMillis()
                                    if (now - lastCenterTapMs.value < DOUBLE_TAP_WINDOW_MS) {
                                        pendingTapJob.value?.cancel()
                                        pendingTapJob.value = null
                                        lastCenterTapMs.value = 0L
                                        dispatch(cfg.doubleTapCenter)
                                    } else {
                                        lastCenterTapMs.value = now
                                        pendingTapJob.value?.cancel()
                                        pendingTapJob.value =
                                            scope.launch {
                                                delay(DOUBLE_TAP_WINDOW_MS)
                                                lastCenterTapMs.value = 0L
                                                dispatch(action)
                                            }
                                    }
                                } else {
                                    dispatch(action)
                                }
                            }
                            if (latestIsTtsPlayerActive && format != BookFormat.PDF) {
                                val rootView = fragment.view
                                val webView = rootView?.let { findActiveWebView(it) }
                                if (webView != null) {
                                    val densityScale =
                                        webView.resources.displayMetrics.density
                                            .coerceAtLeast(1f)
                                    val cssX = event.point.x / densityScale
                                    val cssY = event.point.y / densityScale
                                    webView.post {
                                        webView.evaluateJavascript(buildTapSentenceHitTestScript(cssX, cssY)) { raw ->
                                            val sentence = decodeJsStringResult(raw)
                                            if (!sentence.isNullOrBlank()) {
                                                if (latestTtsDoubleTapToJump) {
                                                    val now = System.currentTimeMillis()
                                                    if (now - lastSentenceTapMs.value < SENTENCE_DOUBLE_TAP_MS &&
                                                        lastSentenceTapText.value == sentence
                                                    ) {
                                                        pendingSentenceTapJob.value?.cancel()
                                                        pendingSentenceTapJob.value = null
                                                        pendingTapJob.value?.cancel()
                                                        pendingTapJob.value = null
                                                        lastSentenceTapMs.value = 0L
                                                        lastSentenceTapText.value = null
                                                        webView.evaluateJavascript(
                                                            "window.getSelection && window.getSelection().removeAllRanges();",
                                                            null,
                                                        )
                                                        latestOnTtsTapSentence?.invoke(latestActiveHref, sentence)
                                                    } else {
                                                        lastSentenceTapMs.value = now
                                                        lastSentenceTapText.value = sentence
                                                        pendingSentenceTapJob.value?.cancel()
                                                        pendingSentenceTapJob.value =
                                                            scope.launch {
                                                                delay(SENTENCE_DOUBLE_TAP_MS)
                                                                lastSentenceTapMs.value = 0L
                                                                lastSentenceTapText.value = null
                                                                runDefaultTap()
                                                            }
                                                    }
                                                } else {
                                                    latestOnTtsTapSentence?.invoke(latestActiveHref, sentence)
                                                }
                                            } else {
                                                pendingSentenceTapJob.value?.cancel()
                                                pendingSentenceTapJob.value = null
                                                lastSentenceTapMs.value = 0L
                                                lastSentenceTapText.value = null
                                                runDefaultTap()
                                            }
                                        }
                                    }
                                    return true
                                }
                            }
                            runDefaultTap()
                            return true
                        }
                    }
                (fragment as? VisualNavigator)?.addInputListener(tapListener)

                onDispose {
                    (fragment as? VisualNavigator)?.removeInputListener(tapListener)
                    controller.navigator = null
                    activity.supportFragmentManager.findFragmentByTag(fragmentTag)?.let { existing ->
                        runCatching {
                            activity.supportFragmentManager.commitNow(allowStateLoss = true) {
                                remove(existing)
                            }
                        }
                    }
                }
            }

            LaunchedEffect(openedPublication, controller.navigator) {
                val nav = controller.navigator ?: return@LaunchedEffect
                nav.currentLocator.collectLatest { locator ->
                    val data = ReadiumPublicationSession.toLocatorData(locator)
                    activeHref = data.href
                    onLocatorChanged(data)
                }
            }

            LaunchedEffect(epubPreferences, controller.navigator) {
                val epubNav = controller.navigator as? EpubNavigatorFragment ?: return@LaunchedEffect
                epubNav.submitPreferences(epubPreferences)
            }

            LaunchedEffect(annotations, isSystemDark, controller.navigator) {
                val decorable = controller.navigator as? DecorableNavigator ?: return@LaunchedEffect
                val decorations = buildEpubDecorations(annotations, isDark = isSystemDark)
                decorable.applyDecorations(decorations, group = EPUB_DECORATION_GROUP_ANNOTATIONS)
            }

            // Apply scoped CSS (including base64-inlined custom @font-face rules, font weight, margins, and columns)
            // into the active EPUB WebView(s) whenever settings, orientation, or chapter href change.
            val effectiveSettings =
                if (ttsFontScaleMultiplier == 1f) {
                    settings
                } else {
                    settings.copy(
                        fontSizeScale =
                            (settings.sanitizedFontSizeScale * ttsFontScaleMultiplier)
                                .coerceIn(ReaderSettings.MIN_FONT_SCALE, ReaderSettings.MAX_FONT_SCALE * 1.5f),
                    )
                }
            LaunchedEffect(effectiveSettings, isLandscape, isSystemDark, activeHref, controller.navigator) {
                val epubNav = controller.navigator as? EpubNavigatorFragment ?: return@LaunchedEffect
                val css =
                    withContext(Dispatchers.IO) {
                        ReaderStyleMapper.generateScopedCss(
                            settings = effectiveSettings,
                            isFixedLayout = openedPublication.isFixedLayout,
                            isLandscape = isLandscape,
                            systemIsDark = isSystemDark,
                            inlineFontDataUriProvider = ::encodeCustomFontAsDataUri,
                        )
                    }
                val script = ReaderStyleMapper.buildStyleInjectionScript(css)
                val rootView = epubNav.view
                if (rootView != null) {
                    injectScriptIntoWebViews(rootView, script)
                }
            }

            // Highlight currently spoken sentence in EPUB WebView(s) during TTS player mode.
            LaunchedEffect(
                isTtsPlayerActive,
                activeTtsSentence?.text,
                activeHref,
                ttsHighlightHex,
                autoScrollToHighlight,
                controller.navigator,
            ) {
                val epubNav = controller.navigator as? EpubNavigatorFragment ?: return@LaunchedEffect
                val rootView = epubNav.view ?: return@LaunchedEffect
                val script =
                    buildTtsHighlightScript(
                        sentenceText = if (isTtsPlayerActive) activeTtsSentence?.text else null,
                        highlightColorHex = ttsHighlightHex,
                        scrollIntoView = autoScrollToHighlight,
                    )
                injectScriptIntoWebViews(rootView, script)
            }

            // Apply non-destructive Simplified/Traditional Chinese conversion for reflowable EPUBs.
            LaunchedEffect(
                settings.chineseScriptMode,
                activeHref,
                openedPublication.isFixedLayout,
                controller.navigator,
            ) {
                val epubNav = controller.navigator as? EpubNavigatorFragment ?: return@LaunchedEffect
                if (openedPublication.isFixedLayout) return@LaunchedEffect
                val mode = settings.chineseScriptMode
                if (mode == ChineseScriptMode.ORIGINAL) {
                    val rootView = epubNav.view?.takeIf { epubNav.isAdded } ?: return@LaunchedEffect
                    injectScriptIntoWebViews(rootView, EpubChineseScriptBridge.buildRestoreScript())
                    return@LaunchedEffect
                }
                withContext(Dispatchers.IO) {
                    ChineseScriptConverter.ensureInitialized(context)
                }
                delay(CHINESE_SCRIPT_DOM_SETTLE_MS)
                val rootView = epubNav.view?.takeIf { epubNav.isAdded } ?: return@LaunchedEffect
                val effectScope = this
                val extractScript = EpubChineseScriptBridge.buildExtractTextsScript()
                injectScriptIntoWebViews(rootView, extractScript) { webView, rawResult ->
                    convertAndApplyToWebView(effectScope, epubNav, webView, rawResult, mode)
                }
            }
        }

        val activeGesture = settings.effectiveGestureConfig(settings.readingMode)
        val stripWidthDp = activeGesture.edgeStripWidthDp.dp
        val topGuardDp = activeGesture.topEdgeGuardDp.dp
        val leftAction = activeGesture.leftEdgeDrag
        if (leftAction != EdgeDragAction.NONE) {
            Box(
                modifier =
                    Modifier
                        .align(Alignment.CenterStart)
                        .padding(top = topGuardDp)
                        .width(stripWidthDp)
                        .fillMaxHeight()
                        .pointerInput(leftAction) {
                            detectVerticalDragGestures { _, dragAmount ->
                                val delta = -dragAmount / BRIGHTNESS_DRAG_DIVISOR
                                val edgeHandler = latestOnEdgeDragDelta
                                if (edgeHandler != null) {
                                    edgeHandler(leftAction, delta)
                                } else if (leftAction == EdgeDragAction.BRIGHTNESS) {
                                    latestOnBrightnessDelta(delta)
                                }
                            }
                        },
            )
        }
        val rightAction = activeGesture.rightEdgeDrag
        if (rightAction != EdgeDragAction.NONE) {
            Box(
                modifier =
                    Modifier
                        .align(Alignment.CenterEnd)
                        .padding(top = topGuardDp)
                        .width(stripWidthDp)
                        .fillMaxHeight()
                        .pointerInput(rightAction) {
                            detectVerticalDragGestures { _, dragAmount ->
                                val delta = -dragAmount / BRIGHTNESS_DRAG_DIVISOR
                                val edgeHandler = latestOnEdgeDragDelta
                                if (edgeHandler != null) {
                                    edgeHandler(rightAction, delta)
                                } else if (rightAction == EdgeDragAction.BRIGHTNESS) {
                                    latestOnBrightnessDelta(delta)
                                }
                            }
                        },
            )
        }
    }
}

private fun encodeCustomFontAsDataUri(font: CustomFont): String? =
    runCatching {
        val file =
            if (font.filePath.startsWith("file:")) {
                File(URI(font.filePath))
            } else {
                File(font.filePath)
            }
        if (!file.exists() || !file.isFile) return null
        val bytes = file.readBytes()
        val mime =
            when (font.format.lowercase()) {
                "woff2" -> "font/woff2"
                "otf" -> "font/otf"
                else -> "font/ttf"
            }
        val b64 = Base64.encodeToString(bytes, Base64.NO_WRAP)
        "data:$mime;base64,$b64"
    }.getOrNull()

private fun injectScriptIntoWebViews(
    root: View,
    script: String,
    onResult: ((WebView, String?) -> Unit)? = null,
) {
    if (root is WebView) {
        root.post {
            if (onResult == null) {
                root.evaluateJavascript(script, null)
            } else {
                root.evaluateJavascript(script) { raw ->
                    onResult(root, raw)
                }
            }
        }
        return
    }
    if (root is ViewGroup) {
        for (i in 0 until root.childCount) {
            injectScriptIntoWebViews(root.getChildAt(i), script, onResult)
        }
    }
}

private fun isWebViewReady(
    scope: CoroutineScope,
    epubNav: EpubNavigatorFragment,
    webView: WebView,
): Boolean = scope.isActive && epubNav.isAdded && epubNav.view != null && webView.isAttachedToWindow

private fun convertAndApplyToWebView(
    scope: CoroutineScope,
    epubNav: EpubNavigatorFragment,
    webView: WebView,
    rawResult: String?,
    mode: ChineseScriptMode,
) {
    if (!isWebViewReady(scope, epubNav, webView)) return
    val texts = EpubChineseScriptBridge.parseExtractedTexts(rawResult)
    if (texts.isEmpty()) return
    scope.launch {
        val replacements =
            withContext(Dispatchers.Default) {
                EpubChineseScriptBridge.convertBatch(texts, mode)
            }
        val applyScript =
            if (replacements.isEmpty()) {
                EpubChineseScriptBridge.buildRestoreScript()
            } else {
                EpubChineseScriptBridge.buildApplyScript(replacements)
            }
        webView.post {
            if (isWebViewReady(scope, epubNav, webView)) {
                webView.evaluateJavascript(applyScript, null)
            }
        }
    }
}

private fun findActiveWebView(root: View): WebView? {
    if (root is WebView && root.visibility == View.VISIBLE && root.width > 0 && root.height > 0) {
        return root
    }
    if (root is ViewGroup) {
        for (i in 0 until root.childCount) {
            val found = findActiveWebView(root.getChildAt(i))
            if (found != null) return found
        }
    }
    return null
}

private fun decodeJsStringResult(raw: String?): String? {
    if (raw.isNullOrBlank() || raw == "null" || raw == "undefined") return null
    return runCatching { JSONObject("{\"v\":$raw}").optString("v", "") }.getOrNull()?.takeIf { it.isNotBlank() }
}

private fun buildTtsHighlightScript(
    sentenceText: String?,
    highlightColorHex: String,
    scrollIntoView: Boolean = true,
): String {
    val targetJson = if (sentenceText.isNullOrBlank()) "null" else JSONObject.quote(sentenceText.trim())
    val bgJson = JSONObject.quote(highlightColorHex)
    return """
        (function() {
          try {
            var marks = document.querySelectorAll('mark[data-reader-tts="1"]');
            for (var i = 0; i < marks.length; i++) {
              var m = marks[i];
              var p = m.parentNode;
              if (p) {
                while (m.firstChild) p.insertBefore(m.firstChild, m);
                p.removeChild(m);
                p.normalize();
              }
            }
            var needle = $targetJson;
            if (!needle) return;
            var walker = document.createTreeWalker(document.body, NodeFilter.SHOW_TEXT, null);
            var node;
            while ((node = walker.nextNode())) {
              var text = node.nodeValue || '';
              var idx = text.indexOf(needle);
              if (idx < 0 && needle.length > 24) {
                idx = text.indexOf(needle.slice(0, 24));
              }
              if (idx >= 0) {
                var endIdx = Math.min(text.length, idx + needle.length);
                var range = document.createRange();
                range.setStart(node, idx);
                range.setEnd(node, endIdx);
                var mark = document.createElement('mark');
                mark.setAttribute('data-reader-tts', '1');
                mark.style.backgroundColor = $bgJson;
                mark.style.color = 'inherit';
                mark.style.borderRadius = '6px';
                mark.style.padding = '1px 3px';
                mark.style.boxDecorationBreak = 'clone';
                mark.style.webkitBoxDecorationBreak = 'clone';
                range.surroundContents(mark);
                if ($scrollIntoView && mark.scrollIntoView) {
                  mark.scrollIntoView({ block: 'nearest', behavior: 'smooth' });
                }
                break;
              }
            }
          } catch (e) {}
        })();
        """.trimIndent()
}

private fun buildTapSentenceHitTestScript(
    cssX: Float,
    cssY: Float,
): String =
    """
    (function() {
      try {
        var x = $cssX, y = $cssY;
        var range = null;
        if (document.caretRangeFromPoint) {
          range = document.caretRangeFromPoint(x, y);
        } else if (document.caretPositionFromPoint) {
          var pos = document.caretPositionFromPoint(x, y);
          if (pos) {
            range = document.createRange();
            range.setStart(pos.offsetNode, pos.offset);
            range.setEnd(pos.offsetNode, pos.offset);
          }
        }
        if (!range || !range.startContainer || range.startContainer.nodeType !== 3) return null;
        var node = range.startContainer;
        var text = node.nodeValue || '';
        if (!text.trim()) return null;
        var offset = range.startOffset;
        var charIdx = Math.min(Math.max(0, offset), text.length - 1);
        var probe = document.createRange();
        probe.setStart(node, charIdx);
        probe.setEnd(node, Math.min(text.length, charIdx + 1));
        var rects = probe.getClientRects();
        var hit = false;
        for (var i = 0; i < rects.length; i++) {
          var r = rects[i];
          if (x >= r.left - 8 && x <= r.right + 8 && y >= r.top - 8 && y <= r.bottom + 8) {
            hit = true;
            break;
          }
        }
        if (!hit) return null;
        var delims = /[。！？!?；;\n]/;
        var start = charIdx;
        while (start > 0 && !delims.test(text[start - 1])) {
          if (text[start - 1] === '.' && /\s/.test(text[start] || '')) break;
          start--;
        }
        var end = charIdx;
        while (end < text.length && !delims.test(text[end])) {
          if (text[end] === '.' && (end + 1 >= text.length || /\s/.test(text[end + 1]))) {
            end++;
            break;
          }
          end++;
        }
        if (end < text.length && delims.test(text[end])) end++;
        var sentence = text.slice(start, end).trim();
        return sentence.length > 0 ? sentence : null;
      } catch (e) { return null; }
    })();
    """.trimIndent()

private const val BRIGHTNESS_DRAG_DIVISOR = 600f
private const val DOUBLE_TAP_WINDOW_MS = 250L
private const val SENTENCE_DOUBLE_TAP_MS = 320L
private const val CHINESE_SCRIPT_DOM_SETTLE_MS = 250L
