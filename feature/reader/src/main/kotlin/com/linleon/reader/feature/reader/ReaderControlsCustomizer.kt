package com.linleon.reader.feature.reader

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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.composables.icons.lucide.Bookmark
import com.composables.icons.lucide.BookmarkCheck
import com.composables.icons.lucide.Focus
import com.composables.icons.lucide.FolderPlus
import com.composables.icons.lucide.Heading
import com.composables.icons.lucide.List
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Search
import com.composables.icons.lucide.Volume2
import com.composables.icons.lucide.X
import com.linleon.reader.core.ui.components.QuietGroupCard
import com.linleon.reader.core.ui.components.QuietHairlineDivider
import com.linleon.reader.core.ui.components.QuietSegmentedControl
import com.linleon.reader.core.ui.components.QuietSwitchRow
import com.linleon.reader.core.ui.theme.QuietChromeTokens
import com.linleon.reader.model.ReaderSettings

/** Reader controls that users can freely place in the Top Bar, Bottom Tab Bar, or ⋯ Overflow Menu. */
internal enum class ReaderControlItem(
    val id: String,
    val label: String,
    val isPanel: Boolean,
    val textBookOnly: Boolean = false,
) {
    CHAPTERS(id = "chapters", label = "Contents", isPanel = true),
    STYLE(id = "style", label = "Appearance", isPanel = true),
    VOICE(id = "voice", label = "Read aloud", isPanel = true),
    SEARCH(id = "search", label = "Lookup", isPanel = false),
    BOOKMARK(id = "bookmark", label = "Bookmark", isPanel = false),
    COLLECTIONS(id = "collections", label = "Collections", isPanel = false),
    FOCUS(id = "focus", label = "Focus mode", isPanel = false),
    HEADINGS(id = "headings", label = "Headings", isPanel = false, textBookOnly = true),
    ;

    companion object {
        fun fromId(id: String): ReaderControlItem? = entries.firstOrNull { it.id == id }
    }
}

internal enum class ReaderControlPlacement { TOP, BOTTOM, MENU }

internal fun resolveControlPlacement(
    controlId: String,
    settings: ReaderSettings,
): ReaderControlPlacement =
    when {
        controlId in settings.readerTopBarItems -> ReaderControlPlacement.TOP
        controlId in settings.readerBottomBarItems -> ReaderControlPlacement.BOTTOM
        else -> ReaderControlPlacement.MENU
    }

internal fun applyControlPlacement(
    settings: ReaderSettings,
    controlId: String,
    placement: ReaderControlPlacement,
): ReaderSettings {
    val cleanTop = settings.readerTopBarItems.filterNot { it == controlId }
    val cleanBottom = settings.readerBottomBarItems.filterNot { it == controlId }
    return when (placement) {
        ReaderControlPlacement.TOP ->
            settings.copy(readerTopBarItems = cleanTop + controlId, readerBottomBarItems = cleanBottom)
        ReaderControlPlacement.BOTTOM ->
            settings.copy(readerTopBarItems = cleanTop, readerBottomBarItems = cleanBottom + controlId)
        ReaderControlPlacement.MENU ->
            settings.copy(readerTopBarItems = cleanTop, readerBottomBarItems = cleanBottom)
    }
}

@Composable
internal fun ReaderControlIcon(
    item: ReaderControlItem,
    isBookmarked: Boolean,
    tint: Color,
    iconSize: Dp = 20.dp,
) {
    when (item) {
        ReaderControlItem.CHAPTERS ->
            Icon(Lucide.List, contentDescription = item.label, tint = tint, modifier = Modifier.size(iconSize))
        ReaderControlItem.STYLE ->
            Text(
                text = "Aa",
                fontSize = 17.sp,
                fontWeight = FontWeight.SemiBold,
                color = tint,
            )
        ReaderControlItem.VOICE ->
            Icon(Lucide.Volume2, contentDescription = item.label, tint = tint, modifier = Modifier.size(iconSize))
        ReaderControlItem.SEARCH ->
            Icon(Lucide.Search, contentDescription = item.label, tint = tint, modifier = Modifier.size(iconSize))
        ReaderControlItem.BOOKMARK ->
            Icon(
                imageVector = if (isBookmarked) Lucide.BookmarkCheck else Lucide.Bookmark,
                contentDescription = item.label,
                tint = tint,
                modifier = Modifier.size(iconSize),
            )
        ReaderControlItem.COLLECTIONS ->
            Icon(Lucide.FolderPlus, contentDescription = item.label, tint = tint, modifier = Modifier.size(iconSize))
        ReaderControlItem.FOCUS ->
            Icon(Lucide.Focus, contentDescription = item.label, tint = tint, modifier = Modifier.size(iconSize))
        ReaderControlItem.HEADINGS ->
            Icon(Lucide.Heading, contentDescription = item.label, tint = tint, modifier = Modifier.size(iconSize))
    }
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
    content: @Composable () -> Unit,
) {
    Box(
        modifier =
            Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.28f))
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = onDismiss,
                ),
        contentAlignment = Alignment.Center,
    ) {
        Surface(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 24.dp)
                    .heightIn(min = 240.dp, max = maxHeight)
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                    ) {},
            shape = RoundedCornerShape(22.dp),
            color = chrome.surface,
            contentColor = chrome.ink,
            border = BorderStroke(1.dp, chrome.border),
            tonalElevation = 0.dp,
            shadowElevation = 18.dp,
        ) {
            Column(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .padding(start = 18.dp, end = 8.dp, top = 10.dp, bottom = 6.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = chrome.ink,
                    )
                    IconButton(onClick = onDismiss) {
                        Icon(Lucide.X, contentDescription = "Close", tint = chrome.inkMuted, modifier = Modifier.size(19.dp))
                    }
                }
                HorizontalDivider(thickness = 1.dp, color = chrome.borderSubtle)
                Box(
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .weight(1f, fill = false)
                            .background(chrome.surface)
                            .padding(bottom = 12.dp),
                ) {
                    content()
                }
            }
        }
    }
}

/** Modal Quiet Reader customizer for toggling the bottom tab bar and placing controls across Top / Bottom / ⋯ Menu. */
@Composable
internal fun CustomizeReaderControlsDialog(
    settings: ReaderSettings,
    chrome: QuietChromeTokens,
    isTextBook: Boolean,
    onUpdateSettings: ((ReaderSettings) -> ReaderSettings) -> Unit,
    onDismiss: () -> Unit,
) {
    val visibleControls =
        remember(isTextBook) {
            ReaderControlItem.entries.filter { !it.textBookOnly || isTextBook }
        }
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Surface(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 24.dp),
            shape = RoundedCornerShape(24.dp),
            color = chrome.surface,
            contentColor = chrome.ink,
            border = BorderStroke(1.dp, chrome.border),
            tonalElevation = 0.dp,
            shadowElevation = 18.dp,
        ) {
            Column(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "Customize reader",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = chrome.ink,
                    )
                    IconButton(onClick = onDismiss) {
                        Icon(Lucide.X, contentDescription = "Close", tint = chrome.inkMuted, modifier = Modifier.size(19.dp))
                    }
                }

                Column(
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .weight(1f, fill = false)
                            .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    QuietGroupCard(chrome = chrome) {
                        QuietSwitchRow(
                            title = "Show bottom tab bar",
                            subtitle = "When hidden, bottom bar shows only the progress drawer and controls fold into ⋯",
                            checked = settings.showReaderBottomTabBar,
                            onCheckedChange = { enabled ->
                                onUpdateSettings { it.copy(showReaderBottomTabBar = enabled) }
                            },
                            chrome = chrome,
                        )
                    }

                    QuietGroupCard(chrome = chrome) {
                        Text(
                            text = "Control placement",
                            style = MaterialTheme.typography.titleSmall,
                            color = chrome.ink,
                        )
                        Text(
                            text = "Top bar & ⋯ items open as floating popovers. Bottom items open in the drawer.",
                            style = MaterialTheme.typography.bodySmall,
                            color = chrome.inkMuted,
                        )
                        visibleControls.forEachIndexed { index, item ->
                            if (index > 0) QuietHairlineDivider(chrome)
                            val placement = resolveControlPlacement(item.id, settings)
                            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    ReaderControlIcon(item = item, isBookmarked = false, tint = chrome.inkMuted, iconSize = 16.dp)
                                    Text(
                                        text = item.label,
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = FontWeight.Medium,
                                        color = chrome.ink,
                                    )
                                }
                                QuietSegmentedControl(
                                    items = listOf("Top", "Bottom", "⋯ Menu"),
                                    selectedIndex =
                                        when (placement) {
                                            ReaderControlPlacement.TOP -> 0
                                            ReaderControlPlacement.BOTTOM -> 1
                                            ReaderControlPlacement.MENU -> 2
                                        },
                                    onSelect = { idx ->
                                        val nextPlacement =
                                            when (idx) {
                                                0 -> ReaderControlPlacement.TOP
                                                1 -> ReaderControlPlacement.BOTTOM
                                                else -> ReaderControlPlacement.MENU
                                            }
                                        onUpdateSettings { current ->
                                            applyControlPlacement(current, item.id, nextPlacement)
                                        }
                                    },
                                    chrome = chrome,
                                )
                            }
                        }
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    TextButton(
                        onClick = {
                            onUpdateSettings {
                                it.copy(
                                    showReaderBottomTabBar = true,
                                    readerBottomBarItems = ReaderSettings.DEFAULT_READER_BOTTOM_BAR_ITEMS,
                                    readerTopBarItems = ReaderSettings.DEFAULT_READER_TOP_BAR_ITEMS,
                                )
                            }
                        },
                    ) {
                        Text("Reset defaults", color = chrome.inkMuted)
                    }
                    Spacer(Modifier.weight(1f))
                    TextButton(onClick = onDismiss) {
                        Text("Done", color = chrome.accent, fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        }
    }
}
