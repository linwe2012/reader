package com.linleon.reader.feature.reader

import android.content.Context
import android.view.ActionMode
import android.view.Menu
import android.view.MenuItem
import com.linleon.reader.feature.reader.lookup.ExternalDictionaryApp
import com.linleon.reader.feature.reader.lookup.ExternalDictionaryApps
import com.linleon.reader.feature.reader.session.ReadiumPublicationSession
import com.linleon.reader.model.Bookmark
import com.linleon.reader.model.LocatorCodec
import com.linleon.reader.model.LocatorData
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import org.readium.r2.navigator.Decoration
import org.readium.r2.navigator.SelectableNavigator
import org.readium.r2.shared.ExperimentalReadiumApi
import org.readium.r2.shared.publication.Locator
import com.linleon.reader.core.ui.R as UiR

internal const val EPUB_DECORATION_GROUP_ANNOTATIONS = "reader_annotations"
internal const val EPUB_HIGHLIGHT_DARK_ARGB: Int = 0x4AD6A84A
internal const val EPUB_HIGHLIGHT_LIGHT_ARGB: Int = 0x55F2C94C
internal val EPUB_UNDERLINE_DARK_ARGB: Int = 0xCCE8E2D5.toInt()
internal val EPUB_UNDERLINE_LIGHT_ARGB: Int = 0xB32C2825.toInt()
private const val LINE_HREF_PREFIX = "line:"

/** Callbacks invoked from the EPUB inline text selection ActionMode toolbar. */
internal data class EpubSelectionCallbacks(
    val onDefine: ((String) -> Unit)? = null,
    val onHighlight: ((LocatorData, String) -> Unit)? = null,
    val onUnderline: ((LocatorData, String) -> Unit)? = null,
    val onNote: ((LocatorData, String) -> Unit)? = null,
    val externalApps: List<ExternalDictionaryApp> = emptyList(),
)

/**
 * Custom Readium EPUB selection [ActionMode.Callback] exposing localized Define, Highlight,
 * Underline, and Note actions while preserving system actions such as Copy and Select All.
 */
@OptIn(ExperimentalReadiumApi::class)
internal class EpubSelectionActionModeCallback(
    private val context: Context,
    private val scope: CoroutineScope,
    private val navigatorProvider: () -> SelectableNavigator?,
    private val callbacksProvider: () -> EpubSelectionCallbacks,
) : ActionMode.Callback {
    override fun onCreateActionMode(
        mode: ActionMode?,
        menu: Menu?,
    ): Boolean =
        if (menu == null) {
            false
        } else {
            val callbacks = callbacksProvider()
            callbacks.externalApps.forEachIndexed { index, app ->
                val itemId = ACTION_EXTERNAL_APP_BASE_ID + index
                if (menu.findItem(itemId) == null) {
                    menu
                        .add(Menu.NONE, itemId, ORDER_EXTERNAL_BASE + index, app.label)
                        .setShowAsAction(MenuItem.SHOW_AS_ACTION_IF_ROOM)
                }
            }
            if (callbacks.onDefine != null) {
                addActionIfMissing(menu, ACTION_DEFINE_ID, ORDER_DEFINE, UiR.string.annotation_define)
            }
            if (callbacks.onHighlight != null) {
                addActionIfMissing(menu, ACTION_HIGHLIGHT_ID, ORDER_HIGHLIGHT, UiR.string.annotation_highlight)
            }
            if (callbacks.onUnderline != null) {
                addActionIfMissing(menu, ACTION_UNDERLINE_ID, ORDER_UNDERLINE, UiR.string.annotation_underline)
            }
            if (callbacks.onNote != null) {
                addActionIfMissing(menu, ACTION_NOTE_ID, ORDER_NOTE, UiR.string.annotation_note)
            }
            true
        }

    override fun onPrepareActionMode(
        mode: ActionMode?,
        menu: Menu?,
    ): Boolean = false

    override fun onActionItemClicked(
        mode: ActionMode?,
        item: MenuItem?,
    ): Boolean {
        val actionId = item?.itemId
        return if (actionId == null || !isHandledActionId(actionId)) {
            false
        } else {
            handleSelectionAction(actionId, mode)
            true
        }
    }

    override fun onDestroyActionMode(mode: ActionMode?) = Unit

    private fun handleSelectionAction(
        actionId: Int,
        mode: ActionMode?,
    ) {
        val navigator = navigatorProvider()
        if (navigator == null) {
            runCatching { mode?.finish() }
            return
        }
        scope.launch {
            val selection = runCatching { navigator.currentSelection() }.getOrNull()
            val locatorData = selection?.locator?.let(ReadiumPublicationSession::toLocatorData)
            val selectedText = locatorData?.highlightText?.trim().orEmpty()
            if (locatorData != null && selectedText.isNotEmpty()) {
                dispatchAction(actionId, locatorData, selectedText, callbacksProvider())
            }
            runCatching { navigator.clearSelection() }
            runCatching { mode?.finish() }
        }
    }

    private fun addActionIfMissing(
        menu: Menu,
        itemId: Int,
        order: Int,
        titleResId: Int,
    ) {
        if (menu.findItem(itemId) == null) {
            menu
                .add(Menu.NONE, itemId, order, context.getString(titleResId))
                .setShowAsAction(MenuItem.SHOW_AS_ACTION_IF_ROOM)
        }
    }

    private fun dispatchAction(
        actionId: Int,
        locator: LocatorData,
        selectedText: String,
        callbacks: EpubSelectionCallbacks,
    ) {
        when (actionId) {
            ACTION_DEFINE_ID -> callbacks.onDefine?.invoke(selectedText)
            ACTION_HIGHLIGHT_ID -> callbacks.onHighlight?.invoke(locator, selectedText)
            ACTION_UNDERLINE_ID -> callbacks.onUnderline?.invoke(locator, selectedText)
            ACTION_NOTE_ID -> callbacks.onNote?.invoke(locator, selectedText)
            else -> {
                val appIndex = actionId - ACTION_EXTERNAL_APP_BASE_ID
                val app = callbacks.externalApps.getOrNull(appIndex)
                if (app != null) {
                    ExternalDictionaryApps.launchApp(context, app, selectedText)
                }
            }
        }
    }

    private fun isHandledActionId(actionId: Int): Boolean =
        actionId in HANDLED_ACTION_IDS ||
            actionId in ACTION_EXTERNAL_APP_BASE_ID until (ACTION_EXTERNAL_APP_BASE_ID + MAX_EXTERNAL_APP_ACTIONS)

    companion object {
        internal const val ACTION_DEFINE_ID = 0x5101
        internal const val ACTION_HIGHLIGHT_ID = 0x5102
        internal const val ACTION_UNDERLINE_ID = 0x5103
        internal const val ACTION_NOTE_ID = 0x5104
        internal const val ACTION_EXTERNAL_APP_BASE_ID = 0x5200
        private const val MAX_EXTERNAL_APP_ACTIONS = 16
        private const val ORDER_EXTERNAL_BASE = 0
        private const val ORDER_DEFINE = 10
        private const val ORDER_HIGHLIGHT = 11
        private const val ORDER_UNDERLINE = 12
        private const val ORDER_NOTE = 13
        private val HANDLED_ACTION_IDS =
            setOf(
                ACTION_DEFINE_ID,
                ACTION_HIGHLIGHT_ID,
                ACTION_UNDERLINE_ID,
                ACTION_NOTE_ID,
            )
    }
}

/**
 * Converts saved [Bookmark] annotations backed by valid Readium JSON locators into Readium
 * [Decoration] overlays for EPUB rendering, skipping plain bookmarks and `line:` text locators.
 */
@OptIn(ExperimentalReadiumApi::class)
internal fun buildEpubDecorations(
    bookmarks: List<Bookmark>,
    isDark: Boolean,
): List<Decoration> {
    val highlightTint = if (isDark) EPUB_HIGHLIGHT_DARK_ARGB else EPUB_HIGHLIGHT_LIGHT_ARGB
    val underlineTint = if (isDark) EPUB_UNDERLINE_DARK_ARGB else EPUB_UNDERLINE_LIGHT_ARGB
    return bookmarks.flatMap { bookmark ->
        val kind = BookmarkAnnotationCodec.kindOf(bookmark)
        val locator =
            if (kind == AnnotationKind.BOOKMARK) {
                null
            } else {
                parseEpubAnnotationLocator(bookmark.locatorJson)
            }
        if (locator == null) {
            emptyList()
        } else {
            decorationsForAnnotation(
                bookmarkId = bookmark.id,
                kind = kind,
                locator = locator,
                highlightTint = highlightTint,
                underlineTint = underlineTint,
            )
        }
    }
}

@OptIn(ExperimentalReadiumApi::class)
private fun decorationsForAnnotation(
    bookmarkId: String,
    kind: AnnotationKind,
    locator: Locator,
    highlightTint: Int,
    underlineTint: Int,
): List<Decoration> =
    when (kind) {
        AnnotationKind.BOOKMARK -> emptyList()
        AnnotationKind.HIGHLIGHT ->
            listOf(
                Decoration(
                    id = "$bookmarkId:hl",
                    locator = locator,
                    style = Decoration.Style.Highlight(tint = highlightTint),
                ),
            )
        AnnotationKind.UNDERLINE ->
            listOf(
                Decoration(
                    id = "$bookmarkId:ul",
                    locator = locator,
                    style = Decoration.Style.Underline(tint = underlineTint),
                ),
            )
        AnnotationKind.HIGHLIGHT_UNDERLINE ->
            listOf(
                Decoration(
                    id = "$bookmarkId:hl",
                    locator = locator,
                    style = Decoration.Style.Highlight(tint = highlightTint),
                ),
                Decoration(
                    id = "$bookmarkId:ul",
                    locator = locator,
                    style = Decoration.Style.Underline(tint = underlineTint),
                ),
            )
        AnnotationKind.NOTE ->
            listOf(
                Decoration(
                    id = "$bookmarkId:note",
                    locator = locator,
                    style = Decoration.Style.Underline(tint = underlineTint),
                ),
            )
    }

/** Parses a non-`line:` Readium [Locator] JSON payload, returning `null` for text-book or invalid entries. */
internal fun parseEpubAnnotationLocator(locatorJson: String): Locator? {
    val decoded =
        if (locatorJson.isBlank()) {
            null
        } else {
            LocatorCodec.decode(locatorJson)
        }
    val locator =
        if (decoded == null || decoded.href.isBlank() || decoded.href.startsWith(LINE_HREF_PREFIX)) {
            null
        } else {
            ReadiumPublicationSession.fromLocatorJson(locatorJson)
        }
    return locator?.takeUnless { parsed ->
        val href = parsed.href.toString()
        href.isBlank() || href.startsWith(LINE_HREF_PREFIX)
    }
}
