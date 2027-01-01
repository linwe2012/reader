package com.linleon.reader.feature.reader

import android.util.Base64
import android.util.LruCache
import android.view.View
import android.view.ViewGroup
import android.webkit.WebView
import android.widget.FrameLayout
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
import com.linleon.reader.model.Bookmark
import com.linleon.reader.model.ChineseScriptMode
import com.linleon.reader.model.CustomFont
import com.linleon.reader.model.EdgeDragAction
import com.linleon.reader.model.GestureResolver
import com.linleon.reader.model.LocatorData
import com.linleon.reader.model.ReaderAction
import com.linleon.reader.model.ReaderSettings
import com.linleon.reader.model.ReadingMode
import com.linleon.reader.model.TapGridCell
import com.linleon.reader.model.TextReplacementRule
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
import org.readium.r2.shared.publication.Link
import java.io.File
import java.net.URI

internal fun findTocLink(
    links: List<Link>,
    href: String,
): Link? =
    links.firstOrNull { it.href.toString() == href }
        ?: links.firstNotNullOfOrNull { findTocLink(it.children, href) }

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
                ?: findTocLink(publication.publication.tableOfContents, href)
                ?: return
        navigator?.go(link, animated = animated)
    }

    fun findActiveWebView(): WebView? = (navigator as? Fragment)?.view?.let(::findActiveWebView)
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
    bookId: String = "",
    warmPool: WarmEpubFragmentPool? = null,
    onFirstVisualPaint: (() -> Unit)? = null,
) {
    val context = LocalContext.current
    val activity = context as? FragmentActivity
    val scope = rememberCoroutineScope()
    val containerSize = LocalWindowInfo.current.containerSize
    val isLandscape = containerSize.width > containerSize.height
    var hostFrame by remember { mutableStateOf<FrameLayout?>(null) }
    var activeHref by remember(openedPublication) { mutableStateOf<String?>(null) }
    val firstPaintNotified = remember(openedPublication) { mutableStateOf(false) }
    val latestBackgroundPreloadEnabled by rememberUpdatedState(settings.epubBackgroundPreloadEnabled)
    val latestPinnedExternalAppIds by rememberUpdatedState(settings.pinnedExternalDictionaryAppIds)
    val latestExternalAppsConfigured by rememberUpdatedState(settings.externalDictionaryAppsConfigured)
    val latestExternalAppPlacements by rememberUpdatedState(settings.externalDictionaryAppPlacements)
    val latestOnFirstVisualPaint by rememberUpdatedState(onFirstVisualPaint)
    val latestAnimateTurns by rememberUpdatedState(
        settings.animatePageTurns && settings.readingMode != ReadingMode.CONTINUOUS_VERTICAL,
    )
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
    val lastSubmittedPreferences = remember(openedPublication) { mutableStateOf<org.readium.r2.navigator.epub.EpubPreferences?>(null) }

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
                    FrameLayout(ctx).also { hostFrame = it }
                },
                update = { frame ->
                    if (hostFrame !== frame) hostFrame = frame
                },
            )

            DisposableEffect(openedPublication, activity, hostFrame) {
                val frame = hostFrame ?: return@DisposableEffect onDispose {}
                val initialReadiumLocator = initialLocator?.toJson()?.let(ReadiumPublicationSession::fromLocatorJson)
                var ownedWarmEntry: WarmEpubFragmentPool.WarmEntry? = null
                val activeTag: String
                val fragment: Fragment =
                    if (format == BookFormat.PDF) {
                        val container = FragmentContainerView(activity).apply { id = View.generateViewId() }
                        frame.removeAllViews()
                        frame.addView(
                            container,
                            ViewGroup.LayoutParams(
                                ViewGroup.LayoutParams.MATCH_PARENT,
                                ViewGroup.LayoutParams.MATCH_PARENT,
                            ),
                        )
                        activeTag = "reader_nav_${container.id}"
                        val pdfFactory =
                            PdfNavigatorFactory(
                                publication = openedPublication.publication,
                                pdfEngineProvider = PdfiumEngineProvider(),
                            )
                        val pdfFragment =
                            pdfFactory
                                .createFragmentFactory(
                                    initialLocator = initialReadiumLocator,
                                ).instantiate(
                                    activity.classLoader,
                                    PdfNavigatorFragment::class.java.name,
                                )
                        activity.supportFragmentManager.commitNow(allowStateLoss = true) {
                            replace(container.id, pdfFragment, activeTag)
                        }
                        pdfFragment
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
                                            externalApps =
                                                com.linleon.reader.feature.reader.lookup.ExternalDictionaryApps.let { helper ->
                                                    helper.resolveVisibleApps(
                                                        installed = helper.queryInstalled(activity),
                                                        pinnedIds = latestPinnedExternalAppIds,
                                                        hasConfiguredPinned = latestExternalAppsConfigured,
                                                        placements = latestExternalAppPlacements,
                                                        surface = com.linleon.reader.feature.reader.lookup.ExternalDictionarySurface.POPUP,
                                                    )
                                                },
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
                        val adopted =
                            warmPool
                                ?.takeIf { bookId.isNotBlank() }
                                ?.acquire(activity, bookId, openedPublication)
                        if (adopted != null) {
                            (adopted.containerView.parent as? ViewGroup)?.removeView(adopted.containerView)
                            frame.removeAllViews()
                            frame.addView(
                                adopted.containerView,
                                ViewGroup.LayoutParams(
                                    ViewGroup.LayoutParams.MATCH_PARENT,
                                    ViewGroup.LayoutParams.MATCH_PARENT,
                                ),
                            )
                            warmPool.selectionCallbackDelegate.delegate = selectionCallback
                            lastSubmittedPreferences.value = adopted.lastSubmittedPreferences
                            ownedWarmEntry = adopted
                            activeTag = adopted.fragmentTag
                            val currentLoc = adopted.fragment.currentLocator.value
                            val needsJump =
                                initialReadiumLocator != null &&
                                    (
                                        currentLoc.href != initialReadiumLocator.href ||
                                            kotlin.math.abs(
                                                (currentLoc.locations.progression ?: 0.0) -
                                                    (initialReadiumLocator.locations.progression ?: 0.0),
                                            ) > 0.005
                                    )
                            if (needsJump) {
                                adopted.fragment.go(initialReadiumLocator, animated = false)
                            } else {
                                firstPaintNotified.value = true
                                latestOnFirstVisualPaint?.invoke()
                            }
                            adopted.fragment
                        } else {
                            val container = FragmentContainerView(activity).apply { id = View.generateViewId() }
                            frame.removeAllViews()
                            frame.addView(
                                container,
                                ViewGroup.LayoutParams(
                                    ViewGroup.LayoutParams.MATCH_PARENT,
                                    ViewGroup.LayoutParams.MATCH_PARENT,
                                ),
                            )
                            activeTag = "reader_nav_${container.id}"
                            val effectiveSelectionCallback =
                                if (warmPool != null) {
                                    warmPool.selectionCallbackDelegate.delegate = selectionCallback
                                    warmPool.selectionCallbackDelegate
                                } else {
                                    selectionCallback
                                }
                            val epubConfig =
                                EpubNavigatorFragment.Configuration(
                                    selectionActionModeCallback = effectiveSelectionCallback,
                                )
                            val epubFactory = EpubNavigatorFactory(openedPublication.publication)
                            lastSubmittedPreferences.value = epubPreferences
                            val epubFragment =
                                epubFactory
                                    .createFragmentFactory(
                                        initialLocator = initialReadiumLocator,
                                        initialPreferences = epubPreferences,
                                        configuration = epubConfig,
                                    ).instantiate(
                                        activity.classLoader,
                                        EpubNavigatorFragment::class.java.name,
                                    ) as EpubNavigatorFragment
                            activity.supportFragmentManager.commitNow(allowStateLoss = true) {
                                replace(container.id, epubFragment, activeTag)
                            }
                            if (warmPool != null && bookId.isNotBlank()) {
                                ownedWarmEntry =
                                    WarmEpubFragmentPool.WarmEntry(
                                        bookId = bookId,
                                        openedPublication = openedPublication,
                                        containerView = container,
                                        fragment = epubFragment,
                                        fragmentTag = activeTag,
                                        lastSubmittedPreferences = epubPreferences,
                                    )
                            }
                            epubFragment
                        }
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
                    val entryToPark = ownedWarmEntry
                    if (entryToPark != null && warmPool != null && latestBackgroundPreloadEnabled) {
                        entryToPark.lastSubmittedPreferences = lastSubmittedPreferences.value
                        warmPool.selectionCallbackDelegate.delegate = null
                        val parked = warmPool.park(activity, entryToPark)
                        if (!parked) {
                            activity.supportFragmentManager.findFragmentByTag(activeTag)?.let { existing ->
                                runCatching {
                                    activity.supportFragmentManager.commitNow(allowStateLoss = true) {
                                        remove(existing)
                                    }
                                }
                            }
                            frame.removeAllViews()
                        }
                    } else {
                        if (warmPool != null) {
                            warmPool.selectionCallbackDelegate.delegate = null
                        }
                        activity.supportFragmentManager.findFragmentByTag(activeTag)?.let { existing ->
                            runCatching {
                                activity.supportFragmentManager.commitNow(allowStateLoss = true) {
                                    remove(existing)
                                }
                            }
                        }
                        frame.removeAllViews()
                    }
                }
            }

            LaunchedEffect(openedPublication, activeHref, controller.navigator) {
                if (firstPaintNotified.value) return@LaunchedEffect
                if (format == BookFormat.PDF) {
                    firstPaintNotified.value = true
                    latestOnFirstVisualPaint?.invoke()
                    return@LaunchedEffect
                }
                val epubNav = controller.navigator as? EpubNavigatorFragment ?: return@LaunchedEffect
                if (activeHref == null) return@LaunchedEffect
                val rootView = epubNav.view
                val webView = rootView?.let(::findActiveWebView)
                if (webView != null) {
                    webView.post {
                        runCatching {
                            webView.postVisualStateCallback(
                                1L,
                                object : WebView.VisualStateCallback() {
                                    override fun onComplete(requestId: Long) {
                                        if (!firstPaintNotified.value) {
                                            firstPaintNotified.value = true
                                            latestOnFirstVisualPaint?.invoke()
                                        }
                                    }
                                },
                            )
                        }.onFailure {
                            if (!firstPaintNotified.value) {
                                firstPaintNotified.value = true
                                latestOnFirstVisualPaint?.invoke()
                            }
                        }
                    }
                }
                delay(900L)
                if (!firstPaintNotified.value) {
                    firstPaintNotified.value = true
                    latestOnFirstVisualPaint?.invoke()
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
                // Skip redundant submitPreferences right after createFragmentFactory already applied initialPreferences.
                if (epubPreferences == lastSubmittedPreferences.value) return@LaunchedEffect
                lastSubmittedPreferences.value = epubPreferences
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
                if (activeHref == null) return@LaunchedEffect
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

            // Apply non-destructive text replacement rules and Simplified/Traditional Chinese conversion for reflowable EPUBs.
            val activeReplacementRules =
                remember(settings.textReplacementRules, bookId) {
                    settings.activeReplacementRulesForBook(bookId.takeIf { it.isNotBlank() })
                }
            LaunchedEffect(
                settings.chineseScriptMode,
                activeReplacementRules,
                activeHref,
                openedPublication.isFixedLayout,
                controller.navigator,
            ) {
                val epubNav = controller.navigator as? EpubNavigatorFragment ?: return@LaunchedEffect
                if (openedPublication.isFixedLayout) return@LaunchedEffect
                val mode = settings.chineseScriptMode
                if (mode == ChineseScriptMode.ORIGINAL && activeReplacementRules.isEmpty()) {
                    val rootView = epubNav.view?.takeIf { epubNav.isAdded } ?: return@LaunchedEffect
                    injectScriptIntoWebViews(rootView, EpubChineseScriptBridge.buildRestoreScript())
                    return@LaunchedEffect
                }
                if (mode != ChineseScriptMode.ORIGINAL) {
                    withContext(Dispatchers.IO) {
                        ChineseScriptConverter.ensureInitialized(context)
                    }
                }
                delay(CHINESE_SCRIPT_DOM_SETTLE_MS)
                val rootView = epubNav.view?.takeIf { epubNav.isAdded } ?: return@LaunchedEffect
                val effectScope = this
                val extractScript =
                    EpubChineseScriptBridge.buildExtractTextsScript(
                        includeNonCjk = activeReplacementRules.isNotEmpty(),
                    )
                injectScriptIntoWebViews(rootView, extractScript) { webView, rawResult ->
                    convertAndApplyToWebView(effectScope, epubNav, webView, rawResult, mode, activeReplacementRules)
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
                                val delta = computeEdgeDragDelta(dragAmount, size.height)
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
                                val delta = computeEdgeDragDelta(dragAmount, size.height)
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

private val customFontDataUriCache = LruCache<String, String>(8)

fun clearCustomFontUriCache() {
    customFontDataUriCache.evictAll()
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
        val cacheKey = "${file.absolutePath}|${file.lastModified()}|${file.length()}"
        customFontDataUriCache.get(cacheKey)?.let { return it }
        val bytes = file.readBytes()
        val mime =
            when (font.format.lowercase()) {
                "woff2" -> "font/woff2"
                "otf" -> "font/otf"
                else -> "font/ttf"
            }
        val b64 = Base64.encodeToString(bytes, Base64.NO_WRAP)
        val uri = "data:$mime;base64,$b64"
        customFontDataUriCache.put(cacheKey, uri)
        uri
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
    replacementRules: List<TextReplacementRule> = emptyList(),
) {
    if (!isWebViewReady(scope, epubNav, webView)) return
    val texts = EpubChineseScriptBridge.parseExtractedTexts(rawResult)
    if (texts.isEmpty()) return
    scope.launch {
        val replacements =
            withContext(Dispatchers.Default) {
                EpubChineseScriptBridge.convertBatch(texts, mode, replacementRules)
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
            var oldSvgs = document.querySelectorAll('svg[data-reader-tts="1"]');
            for (var s = 0; s < oldSvgs.length; s++) {
              if (oldSvgs[s].parentNode) oldSvgs[s].parentNode.removeChild(oldSvgs[s]);
            }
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
                if ($scrollIntoView && node.parentElement && node.parentElement.scrollIntoView) {
                  var br = range.getBoundingClientRect();
                  if (br && (br.top < 0 || br.bottom > window.innerHeight)) {
                    node.parentElement.scrollIntoView({ block: 'nearest', behavior: 'smooth' });
                  }
                }
                var sx = window.scrollX || document.documentElement.scrollLeft || 0;
                var sy = window.scrollY || document.documentElement.scrollTop || 0;
                var padH = 4, padV = 1.5, radius = 7, edgeSnap = 2.5, eps = 0.01, kappa = 0.55228475;
                var clientRects = range.getClientRects();
                var raw = [];
                for (var rIdx = 0; rIdx < clientRects.length; rIdx++) {
                  var cr = clientRects[rIdx];
                  if (cr.width > 0.5 && cr.height > 0.5) {
                    raw.push({
                      left: cr.left + sx - padH,
                      top: cr.top + sy,
                      right: cr.right + sx + padH,
                      bottom: cr.bottom + sy
                    });
                  }
                }
                if (!raw.length) break;
                raw.sort(function(a, b) { return (a.top - b.top) || (a.left - b.left); });
                var lines = [];
                for (var li = 0; li < raw.length; li++) {
                  var b = raw[li];
                  var prev = lines.length ? lines[lines.length - 1] : null;
                  if (prev) {
                    var ov = Math.min(prev.bottom, b.bottom) - Math.max(prev.top, b.top);
                    var mh = Math.min(prev.bottom - prev.top, b.bottom - b.top);
                    if (ov > mh * 0.5) {
                      prev.left = Math.min(prev.left, b.left);
                      prev.top = Math.min(prev.top, b.top);
                      prev.right = Math.max(prev.right, b.right);
                      prev.bottom = Math.max(prev.bottom, b.bottom);
                      continue;
                    }
                  }
                  lines.push({ left: b.left, top: b.top, right: b.right, bottom: b.bottom });
                }
                var groups = [];
                for (var gi = 0; gi < lines.length; gi++) {
                  var cur = lines[gi];
                  var grp = groups.length ? groups[groups.length - 1] : null;
                  var last = grp ? grp[grp.length - 1] : null;
                  var vTol = last ? Math.max(6, (last.bottom - last.top) * 0.45) : 6;
                  if (last && (cur.top - last.bottom) <= vTol && (Math.min(last.right, cur.right) - Math.max(last.left, cur.left)) >= 1) {
                    grp.push(cur);
                  } else {
                    groups.push([cur]);
                  }
                }
                var dParts = [];
                for (var g = 0; g < groups.length; g++) {
                  var gr = groups[g];
                  gr[0].top -= padV;
                  gr[gr.length - 1].bottom += padV;
                  for (var k = 0; k < gr.length - 1; k++) {
                    var seamY = (gr[k].bottom + gr[k + 1].top) * 0.5;
                    gr[k].bottom = seamY;
                    gr[k + 1].top = seamY;
                  }
                  for (var rs = 0; rs < gr.length; ) {
                    var re = rs, minL = gr[rs].left;
                    while (re + 1 < gr.length && Math.abs(gr[re + 1].left - gr[re].left) <= edgeSnap) {
                      re++;
                      if (gr[re].left < minL) minL = gr[re].left;
                    }
                    if (re > rs) { for (var u = rs; u <= re; u++) gr[u].left = minL; }
                    rs = re + 1;
                  }
                  for (var rs2 = 0; rs2 < gr.length; ) {
                    var re2 = rs2, maxR = gr[rs2].right;
                    while (re2 + 1 < gr.length && Math.abs(gr[re2 + 1].right - gr[re2].right) <= edgeSnap) {
                      re2++;
                      if (gr[re2].right > maxR) maxR = gr[re2].right;
                    }
                    if (re2 > rs2) { for (var u2 = rs2; u2 <= re2; u2++) gr[u2].right = maxR; }
                    rs2 = re2 + 1;
                  }
                  var pts = [];
                  for (var p1 = 0; p1 < gr.length; p1++) {
                    pts.push({ x: gr[p1].left, y: gr[p1].top });
                    pts.push({ x: gr[p1].left, y: gr[p1].bottom });
                  }
                  for (var p2 = gr.length - 1; p2 >= 0; p2--) {
                    pts.push({ x: gr[p2].right, y: gr[p2].bottom });
                    pts.push({ x: gr[p2].right, y: gr[p2].top });
                  }
                  var changed = true;
                  while (changed && pts.length >= 3) {
                    changed = false;
                    var dd = [];
                    for (var q = 0; q < pts.length; q++) {
                      var pr = dd.length ? dd[dd.length - 1] : null;
                      if (!pr || Math.abs(pts[q].x - pr.x) > eps || Math.abs(pts[q].y - pr.y) > eps) {
                        dd.push(pts[q]);
                      } else { changed = true; }
                    }
                    while (dd.length >= 2 && Math.abs(dd[0].x - dd[dd.length - 1].x) <= eps && Math.abs(dd[0].y - dd[dd.length - 1].y) <= eps) {
                      dd.pop();
                      changed = true;
                    }
                    pts = dd;
                    if (pts.length < 3) break;
                    var simp = [];
                    for (var q2 = 0; q2 < pts.length; q2++) {
                      var pv = pts[(q2 - 1 + pts.length) % pts.length];
                      var ct = pts[q2];
                      var nx = pts[(q2 + 1) % pts.length];
                      var sxEq = Math.abs(pv.x - ct.x) <= eps && Math.abs(ct.x - nx.x) <= eps;
                      var syEq = Math.abs(pv.y - ct.y) <= eps && Math.abs(ct.y - nx.y) <= eps;
                      if (sxEq || syEq) { changed = true; } else { simp.push(ct); }
                    }
                    pts = simp;
                  }
                  if (pts.length < 4) continue;
                  for (var v = 0; v < pts.length; v++) {
                    var vp = pts[(v - 1 + pts.length) % pts.length];
                    var vc = pts[v];
                    var vn = pts[(v + 1) % pts.length];
                    var dx1 = vp.x - vc.x, dy1 = vp.y - vc.y, l1 = Math.hypot(dx1, dy1);
                    var dx2 = vn.x - vc.x, dy2 = vn.y - vc.y, l2 = Math.hypot(dx2, dy2);
                    if (l1 <= eps || l2 <= eps) continue;
                    var crR = Math.min(radius, l1 * 0.5, l2 * 0.5);
                    var ix = vc.x + (dx1 / l1) * crR, iy = vc.y + (dy1 / l1) * crR;
                    var ox = vc.x + (dx2 / l2) * crR, oy = vc.y + (dy2 / l2) * crR;
                    dParts.push((v === 0 ? 'M ' : 'L ') + ix.toFixed(2) + ' ' + iy.toFixed(2));
                    if (crR > eps) {
                      var c1x = ix + (vc.x - ix) * kappa, c1y = iy + (vc.y - iy) * kappa;
                      var c2x = ox + (vc.x - ox) * kappa, c2y = oy + (vc.y - oy) * kappa;
                      dParts.push('C ' + c1x.toFixed(2) + ' ' + c1y.toFixed(2) + ' ' + c2x.toFixed(2) + ' ' + c2y.toFixed(2) + ' ' + ox.toFixed(2) + ' ' + oy.toFixed(2));
                    } else {
                      dParts.push('L ' + vc.x.toFixed(2) + ' ' + vc.y.toFixed(2));
                    }
                  }
                  dParts.push('Z');
                }
                if (dParts.length) {
                  var svgNS = 'http://www.w3.org/2000/svg';
                  var svg = document.createElementNS(svgNS, 'svg');
                  svg.setAttribute('data-reader-tts', '1');
                  svg.style.position = 'absolute';
                  svg.style.left = '0';
                  svg.style.top = '0';
                  svg.style.width = '1px';
                  svg.style.height = '1px';
                  svg.style.overflow = 'visible';
                  svg.style.pointerEvents = 'none';
                  svg.style.zIndex = '2147483640';
                  var pathEl = document.createElementNS(svgNS, 'path');
                  pathEl.setAttribute('d', dParts.join(' '));
                  pathEl.setAttribute('fill', $bgJson);
                  svg.appendChild(pathEl);
                  document.body.appendChild(svg);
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

private const val DOUBLE_TAP_WINDOW_MS = 250L
private const val SENTENCE_DOUBLE_TAP_MS = 320L
private const val CHINESE_SCRIPT_DOM_SETTLE_MS = 250L
