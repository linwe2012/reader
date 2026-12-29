package com.linleon.reader

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.ScaffoldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import com.composables.icons.lucide.ArrowLeft
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Plus
import com.linleon.reader.core.ui.components.QuietUnderlineTabs
import com.linleon.reader.core.ui.components.ReaderBackButton
import com.linleon.reader.core.ui.components.ReaderTopBar
import com.linleon.reader.core.ui.theme.LocalReaderSpacing
import com.linleon.reader.core.ui.theme.QuietReaderPalettes
import com.linleon.reader.feature.library.FileScanScreen
import com.linleon.reader.feature.library.FileScanScreenCallbacks
import com.linleon.reader.feature.library.FileScanUiState
import com.linleon.reader.feature.sources.SourcesScreen
import com.linleon.reader.feature.sources.SourcesScreenCallbacks
import com.linleon.reader.feature.sources.SourcesUiState
import kotlinx.coroutines.launch
import com.linleon.reader.core.ui.R as UiR

internal const val BOOK_SOURCES_TAB_LOCAL = 0
internal const val BOOK_SOURCES_TAB_REMOTE = 1

/**
 * Unified Book Sources hub combining local folder scanning and remote OPDS/WebDAV/SMB catalogs
 * under a single tabbed view.
 */
@Composable
internal fun BookSourcesScreen(
    fileScanState: FileScanUiState,
    fileScanCallbacks: FileScanScreenCallbacks,
    sourcesState: SourcesUiState,
    sourcesCallbacks: SourcesScreenCallbacks,
    selectedTab: Int,
    onSelectTab: (Int) -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    showBackButton: Boolean = true,
) {
    val spacing = LocalReaderSpacing.current
    val chrome =
        QuietReaderPalettes.deriveChrome(
            bg = MaterialTheme.colorScheme.background,
            ink = MaterialTheme.colorScheme.onBackground,
            accent = MaterialTheme.colorScheme.primary,
        )
    val initialPage = selectedTab.coerceIn(BOOK_SOURCES_TAB_LOCAL, BOOK_SOURCES_TAB_REMOTE)
    val pagerState = rememberPagerState(initialPage = initialPage, pageCount = { 2 })
    val scope = rememberCoroutineScope()
    var addProfileRequestId by remember { mutableIntStateOf(0) }

    LaunchedEffect(selectedTab) {
        val target = selectedTab.coerceIn(BOOK_SOURCES_TAB_LOCAL, BOOK_SOURCES_TAB_REMOTE)
        if (pagerState.currentPage != target) {
            pagerState.scrollToPage(target)
        }
    }
    LaunchedEffect(pagerState.currentPage) {
        if (selectedTab != pagerState.currentPage) {
            onSelectTab(pagerState.currentPage)
        }
    }

    val browsingRemoteCatalog =
        pagerState.currentPage == BOOK_SOURCES_TAB_REMOTE && sourcesState.activeProfile != null
    val topBarTitle =
        if (browsingRemoteCatalog) {
            sourcesState.currentPage?.title
                ?: sourcesState.activeProfile?.name
                ?: stringResource(UiR.string.book_sources_title)
        } else {
            stringResource(UiR.string.book_sources_title)
        }

    BackHandler(enabled = browsingRemoteCatalog) {
        sourcesCallbacks.onBack()
    }

    Scaffold(
        modifier = modifier,
        containerColor = MaterialTheme.colorScheme.background,
        contentWindowInsets = if (showBackButton) ScaffoldDefaults.contentWindowInsets else WindowInsets.statusBars,
        topBar = {
            ReaderTopBar(
                title = topBarTitle,
                onTitleClick =
                    when {
                        browsingRemoteCatalog -> sourcesCallbacks.onBack
                        showBackButton -> onBack
                        else -> null
                    },
                navigationIcon = {
                    if (browsingRemoteCatalog) {
                        ReaderBackButton(onClick = sourcesCallbacks.onBack) {
                            Icon(
                                Lucide.ArrowLeft,
                                contentDescription = stringResource(UiR.string.action_back),
                                tint = chrome.ink,
                            )
                        }
                    } else if (showBackButton) {
                        ReaderBackButton(onClick = onBack) {
                            Icon(
                                Lucide.ArrowLeft,
                                contentDescription = stringResource(UiR.string.action_back),
                                tint = chrome.ink,
                            )
                        }
                    }
                },
                actions = {
                    if (pagerState.currentPage == BOOK_SOURCES_TAB_REMOTE && !browsingRemoteCatalog) {
                        IconButton(onClick = { addProfileRequestId += 1 }) {
                            Icon(
                                Lucide.Plus,
                                contentDescription = stringResource(UiR.string.sources_add),
                                tint = chrome.ink,
                            )
                        }
                    }
                },
            )
        },
    ) { innerPadding ->
        Column(
            modifier =
                Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
        ) {
            if (!browsingRemoteCatalog) {
                QuietUnderlineTabs(
                    labels =
                        listOf(
                            stringResource(UiR.string.book_sources_tab_local),
                            stringResource(UiR.string.book_sources_tab_remote),
                        ),
                    selectedIndex = pagerState.currentPage,
                    onSelect = { idx ->
                        onSelectTab(idx)
                        scope.launch { pagerState.animateScrollToPage(idx) }
                    },
                    chrome = chrome,
                    modifier = Modifier.padding(horizontal = spacing.md, vertical = spacing.xs),
                )
            }
            HorizontalPager(
                state = pagerState,
                userScrollEnabled = !browsingRemoteCatalog,
                modifier = Modifier.fillMaxWidth().weight(1f),
                verticalAlignment = Alignment.Top,
            ) { page ->
                if (page == BOOK_SOURCES_TAB_LOCAL) {
                    FileScanScreen(
                        state = fileScanState,
                        callbacks = fileScanCallbacks,
                        showBackButton = false,
                        showTopBar = false,
                        modifier = Modifier.fillMaxSize(),
                    )
                } else {
                    SourcesScreen(
                        state = sourcesState,
                        callbacks = sourcesCallbacks,
                        showBackButton = false,
                        showTopBar = false,
                        addProfileRequestId = addProfileRequestId,
                        modifier = Modifier.fillMaxSize(),
                    )
                }
            }
        }
    }
}
