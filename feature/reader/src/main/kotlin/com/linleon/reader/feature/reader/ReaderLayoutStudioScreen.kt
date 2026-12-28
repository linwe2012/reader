package com.linleon.reader.feature.reader

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.composables.icons.lucide.ArrowLeft
import com.composables.icons.lucide.ChevronRight
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.SlidersHorizontal
import com.linleon.reader.core.ui.components.QuietGroupCard
import com.linleon.reader.core.ui.components.QuietHairlineDivider
import com.linleon.reader.core.ui.components.QuietSwitchRow
import com.linleon.reader.core.ui.components.ReaderBackButton
import com.linleon.reader.core.ui.components.ReaderTopBar
import com.linleon.reader.core.ui.components.quietCardRowHighlight
import com.linleon.reader.core.ui.localizedLabel
import com.linleon.reader.core.ui.theme.QuietChromeTokens
import com.linleon.reader.core.ui.theme.QuietReaderPalettes
import com.linleon.reader.model.ReaderSettings
import com.linleon.reader.core.ui.R as UiR

/**
 * Full-screen Reader Layout & Bars editor launched from Settings -> Reading.
 * Reuses [ReaderLayoutEditorBody] so it matches the in-reader Customize popup identically.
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
                    TextButton(
                        onClick = {
                            onUpdateSettings {
                                it.copy(
                                    showReaderBottomTabBar = true,
                                    readerBottomBarItems = ReaderSettings.DEFAULT_READER_BOTTOM_BAR_ITEMS,
                                    readerTopBarItems = ReaderSettings.DEFAULT_READER_TOP_BAR_ITEMS,
                                    readerMenuOrder = emptyList(),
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
                    .padding(padding)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            ReaderLayoutEditorBody(
                settings = settings,
                chrome = chrome,
                isTextBook = true,
                onUpdateSettings = onUpdateSettings,
            )

            QuietGroupCard(chrome = chrome) {
                QuietSwitchRow(
                    title = stringResource(UiR.string.reader_bottom_status_bar),
                    subtitle = stringResource(UiR.string.reader_bottom_status_bar_sub),
                    checked = settings.showFooterBar,
                    onCheckedChange = { enabled -> onUpdateSettings { it.copy(showFooterBar = enabled) } },
                    chrome = chrome,
                )
                QuietHairlineDivider(chrome)
                GestureSettingsNavRow(
                    presetLabel = settings.gestureConfig.preset.localizedLabel(),
                    chrome = chrome,
                    onClick = onOpenGestureStudio,
                )
            }

            Spacer(Modifier.height(16.dp))
        }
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
