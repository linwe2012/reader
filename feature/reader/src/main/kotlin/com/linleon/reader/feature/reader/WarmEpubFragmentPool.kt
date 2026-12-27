package com.linleon.reader.feature.reader

import android.content.Context
import android.view.ActionMode
import android.view.Menu
import android.view.MenuItem
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.fragment.app.FragmentActivity
import androidx.fragment.app.FragmentContainerView
import androidx.fragment.app.commitNow
import com.linleon.reader.feature.reader.session.OpenedPublication
import com.linleon.reader.feature.reader.session.ReadiumPublicationSession
import com.linleon.reader.feature.reader.style.ReaderStyleMapper
import com.linleon.reader.model.ReaderSettings
import org.readium.r2.navigator.epub.EpubNavigatorFactory
import org.readium.r2.navigator.epub.EpubNavigatorFragment
import org.readium.r2.navigator.epub.EpubPreferences
import org.readium.r2.shared.ExperimentalReadiumApi
import org.readium.r2.shared.publication.Locator

/**
 * Delegating [ActionMode.Callback] so a pre-mounted or parked [EpubNavigatorFragment]
 * can forward text-selection actions to whichever [ReaderNavigatorHost] currently owns it.
 */
class DelegatingSelectionActionModeCallback : ActionMode.Callback {
    var delegate: ActionMode.Callback? = null

    override fun onCreateActionMode(
        mode: ActionMode,
        menu: Menu,
    ): Boolean = delegate?.onCreateActionMode(mode, menu) ?: false

    override fun onPrepareActionMode(
        mode: ActionMode,
        menu: Menu,
    ): Boolean = delegate?.onPrepareActionMode(mode, menu) ?: false

    override fun onActionItemClicked(
        mode: ActionMode,
        item: MenuItem,
    ): Boolean = delegate?.onActionItemClicked(mode, item) ?: false

    override fun onDestroyActionMode(mode: ActionMode) {
        delegate?.onDestroyActionMode(mode)
    }
}

/**
 * Offscreen, non-interactive host container placed behind the main ComposeView so a parked
 * [EpubNavigatorFragment] keeps full-screen layout dimensions and painted WebView surfaces
 * without ever intercepting touch events or accessibility focus.
 */
class WarmEpubParkingContainer(
    context: Context,
) : FrameLayout(context) {
    init {
        alpha = 0f
        isClickable = false
        isFocusable = false
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
    }

    override fun dispatchTouchEvent(ev: MotionEvent?): Boolean = false

    override fun onInterceptTouchEvent(ev: MotionEvent?): Boolean = false
}

/**
 * 1-slot warm background pool for [EpubNavigatorFragment].
 *
 * Keeps the most recently read (or idle-preloaded) EPUB fragment mounted in a hidden
 * [WarmEpubParkingContainer] so re-opening the same book reparents the live WebView in 0 ms.
 */
@OptIn(ExperimentalReadiumApi::class)
class WarmEpubFragmentPool {
    data class WarmEntry(
        val bookId: String,
        val openedPublication: OpenedPublication,
        val containerView: FragmentContainerView,
        val fragment: EpubNavigatorFragment,
        val fragmentTag: String,
        var lastSubmittedPreferences: EpubPreferences?,
    )

    val selectionCallbackDelegate = DelegatingSelectionActionModeCallback()

    private var parkingHost: WarmEpubParkingContainer? = null
    private var parkedEntry: WarmEntry? = null
    private var activeBookId: String? = null

    /** Attaches the hidden parking container behind the Activity's root content view. */
    fun attachToActivity(activity: FragmentActivity) {
        if (parkingHost != null && parkingHost?.isAttachedToWindow == true) return
        val contentRoot = activity.findViewById<ViewGroup>(android.R.id.content) ?: return
        val host =
            WarmEpubParkingContainer(activity).apply {
                layoutParams =
                    FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.MATCH_PARENT,
                    )
            }
        contentRoot.addView(host, 0)
        parkingHost = host
    }

    /** Returns true if a warm fragment is already parked for [bookId]. */
    fun hasWarmFragmentFor(bookId: String): Boolean = parkedEntry?.bookId == bookId && parkedEntry?.fragment?.isAdded == true

    /** Marks [bookId] as currently open in the foreground reader so idle preloads don't race. */
    fun setActiveBookId(bookId: String?) {
        activeBookId = bookId
    }

    /**
     * Adopts a parked [WarmEntry] matching [bookId] and [openedPublication], detaching its
     * [FragmentContainerView] from the parking host so the caller can attach it directly.
     * Evicts any parked entry belonging to a different book.
     */
    fun acquire(
        activity: FragmentActivity,
        bookId: String,
        openedPublication: OpenedPublication,
    ): WarmEntry? {
        val entry = parkedEntry ?: return null
        if (entry.bookId == bookId &&
            entry.openedPublication.publication === openedPublication.publication &&
            entry.fragment.isAdded
        ) {
            parkedEntry = null
            (entry.containerView.parent as? ViewGroup)?.removeView(entry.containerView)
            return entry
        }
        // Opening a different book: evict the old parked fragment immediately to cap memory.
        clear(activity)
        return null
    }

    /**
     * Parks an active [EpubNavigatorFragment] into the hidden [WarmEpubParkingContainer]
     * when closing the reader back to the Library.
     */
    fun park(
        activity: FragmentActivity,
        entry: WarmEntry,
    ): Boolean {
        val host = parkingHost ?: return false
        if (!entry.fragment.isAdded || activity.isFinishing || activity.isDestroyed) {
            return false
        }
        if (parkedEntry != null && parkedEntry?.fragment !== entry.fragment) {
            clear(activity)
        }
        selectionCallbackDelegate.delegate = null
        (entry.containerView.parent as? ViewGroup)?.removeView(entry.containerView)
        host.addView(
            entry.containerView,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT,
            ),
        )
        parkedEntry = entry
        return true
    }

    /**
     * Convenience entry point callable from modules without a direct Readium classpath dependency.
     */
    fun preloadFromSavedState(
        activity: FragmentActivity,
        bookId: String,
        openedPublication: OpenedPublication,
        locatorJson: String?,
        settings: ReaderSettings,
        isLandscape: Boolean,
        systemIsDark: Boolean,
    ) {
        val initialLocator = locatorJson?.let(ReadiumPublicationSession::fromLocatorJson)
        val initialPreferences =
            ReaderStyleMapper.toEpubPreferences(
                settings = settings,
                isLandscape = isLandscape,
                systemIsDark = systemIsDark,
            )
        preload(
            activity = activity,
            bookId = bookId,
            openedPublication = openedPublication,
            initialLocator = initialLocator,
            initialPreferences = initialPreferences,
        )
    }

    /**
     * Pre-mounts an [EpubNavigatorFragment] in the hidden parking host during Library idle
     * so tapping the most recent EPUB opens immediately with WebView already painted.
     */
    fun preload(
        activity: FragmentActivity,
        bookId: String,
        openedPublication: OpenedPublication,
        initialLocator: Locator?,
        initialPreferences: EpubPreferences,
    ) {
        if (activity.isFinishing || activity.isDestroyed) return
        if (activeBookId != null) return
        if (parkedEntry?.bookId == bookId && parkedEntry?.fragment?.isAdded == true) return
        val host = parkingHost ?: return
        clear(activity)

        val containerId = View.generateViewId()
        val fragmentTag = "warm_epub_$containerId"
        val containerView =
            FragmentContainerView(activity).apply {
                id = containerId
                layoutParams =
                    FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.MATCH_PARENT,
                    )
            }
        host.addView(containerView)

        val config =
            EpubNavigatorFragment.Configuration(
                selectionActionModeCallback = selectionCallbackDelegate,
            )
        val epubFactory = EpubNavigatorFactory(openedPublication.publication)
        val fragment =
            runCatching {
                epubFactory
                    .createFragmentFactory(
                        initialLocator = initialLocator,
                        initialPreferences = initialPreferences,
                        configuration = config,
                    ).instantiate(
                        activity.classLoader,
                        EpubNavigatorFragment::class.java.name,
                    ) as? EpubNavigatorFragment
            }.getOrNull()

        if (fragment == null) {
            host.removeView(containerView)
            return
        }

        val committed =
            runCatching {
                activity.supportFragmentManager.commitNow(allowStateLoss = true) {
                    replace(containerId, fragment, fragmentTag)
                }
                true
            }.getOrDefault(false)

        if (!committed) {
            host.removeView(containerView)
            return
        }

        parkedEntry =
            WarmEntry(
                bookId = bookId,
                openedPublication = openedPublication,
                containerView = containerView,
                fragment = fragment,
                fragmentTag = fragmentTag,
                lastSubmittedPreferences = initialPreferences,
            )
    }

    /** Destroys any parked fragment and frees its WebView immediately. */
    fun clear(activity: FragmentActivity?) {
        val entry = parkedEntry ?: return
        parkedEntry = null
        selectionCallbackDelegate.delegate = null
        if (activity != null && !activity.isDestroyed) {
            runCatching {
                activity.supportFragmentManager.commitNow(allowStateLoss = true) {
                    remove(entry.fragment)
                }
            }
        }
        (entry.containerView.parent as? ViewGroup)?.removeView(entry.containerView)
    }

    /** Detaches the parking host on Activity destruction. */
    fun detachFromActivity(activity: FragmentActivity) {
        clear(activity)
        parkingHost?.let { host ->
            (host.parent as? ViewGroup)?.removeView(host)
        }
        parkingHost = null
    }
}
