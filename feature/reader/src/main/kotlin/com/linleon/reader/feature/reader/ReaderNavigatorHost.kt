package com.linleon.reader.feature.reader

import android.util.Base64
import android.view.View
import android.view.ViewGroup
import android.webkit.WebView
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
import com.linleon.reader.feature.reader.style.ReaderStyleMapper
import com.linleon.reader.model.BookFormat
import com.linleon.reader.model.CustomFont
import com.linleon.reader.model.EdgeDragAction
import com.linleon.reader.model.GestureResolver
import com.linleon.reader.model.LocatorData
import com.linleon.reader.model.ReaderAction
import com.linleon.reader.model.ReaderSettings
import com.linleon.reader.model.TapGridCell
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.readium.adapter.pdfium.navigator.PdfiumEngineProvider
import org.readium.r2.navigator.Navigator
import org.readium.r2.navigator.OverflowableNavigator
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
    val latestContainerWidth by rememberUpdatedState(containerSize.width)
    val latestContainerHeight by rememberUpdatedState(containerSize.height)
    val pendingTapJob = remember { mutableStateOf<Job?>(null) }
    val lastCenterTapMs = remember { mutableStateOf(0L) }

    val isSystemDark = LocalReaderIsDark.current
    val epubPreferences =
        remember(settings, isLandscape, isSystemDark) {
            ReaderStyleMapper.toEpubPreferences(settings, isLandscape = isLandscape, systemIsDark = isSystemDark)
        }

    Box(modifier = modifier.fillMaxSize()) {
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
                        val epubFactory = EpubNavigatorFactory(openedPublication.publication)
                        epubFactory
                            .createFragmentFactory(
                                initialLocator = initialReadiumLocator,
                                initialPreferences = epubPreferences,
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

            // Apply scoped CSS (including base64-inlined custom @font-face rules, font weight, margins, and columns)
            // into the active EPUB WebView(s) whenever settings, orientation, or chapter href change.
            LaunchedEffect(settings, isLandscape, isSystemDark, activeHref, controller.navigator) {
                val epubNav = controller.navigator as? EpubNavigatorFragment ?: return@LaunchedEffect
                val css =
                    withContext(Dispatchers.IO) {
                        ReaderStyleMapper.generateScopedCss(
                            settings = settings,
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
) {
    if (root is WebView) {
        root.post { root.evaluateJavascript(script, null) }
        return
    }
    if (root is ViewGroup) {
        for (i in 0 until root.childCount) {
            injectScriptIntoWebViews(root.getChildAt(i), script)
        }
    }
}

private const val BRIGHTNESS_DRAG_DIVISOR = 600f
private const val DOUBLE_TAP_WINDOW_MS = 250L
