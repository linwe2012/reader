package com.linleon.reader.feature.sources

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.composables.icons.lucide.ArrowLeft
import com.composables.icons.lucide.Book
import com.composables.icons.lucide.ChevronRight
import com.composables.icons.lucide.CircleCheck
import com.composables.icons.lucide.Download
import com.composables.icons.lucide.Folder
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Pause
import com.composables.icons.lucide.Pencil
import com.composables.icons.lucide.Plus
import com.composables.icons.lucide.Search
import com.composables.icons.lucide.Trash2
import com.composables.icons.lucide.X
import com.linleon.reader.core.ui.components.EmptyStateView
import com.linleon.reader.core.ui.components.ErrorStateView
import com.linleon.reader.core.ui.components.LoadingStateView
import com.linleon.reader.core.ui.components.QuietChoicePill
import com.linleon.reader.core.ui.components.QuietSearchBox
import com.linleon.reader.core.ui.components.QuietSnackbarHost
import com.linleon.reader.core.ui.components.QuietTextInput
import com.linleon.reader.core.ui.components.ReaderTopBar
import com.linleon.reader.core.ui.theme.LocalReaderSpacing
import com.linleon.reader.model.BookId
import com.linleon.reader.model.BookIdentity
import com.linleon.reader.model.DownloadState
import com.linleon.reader.model.RemoteEntry
import com.linleon.reader.model.RemoteEntryKind
import com.linleon.reader.model.SourceProfile
import com.linleon.reader.model.SourceType
import java.net.URLDecoder
import kotlin.math.roundToInt
import com.linleon.reader.core.ui.R as UiR

/** Callbacks for SourcesScreen. */
data class SourcesScreenCallbacks(
    val onBack: () -> Unit,
    val onSaveProfile: (
        id: String?,
        name: String,
        type: SourceType,
        hostOrUrl: String,
        shareName: String?,
        username: String,
        password: String?,
    ) -> Unit,
    val onDeleteProfile: (String) -> Unit,
    val onOpenProfile: (SourceProfile) -> Unit,
    val onOpenEntry: (RemoteEntry) -> Unit,
    val onPauseDownload: (BookId) -> Unit,
    val onCancelDownload: (BookId) -> Unit,
    val onLoadNextPage: () -> Unit,
    val onSearchQueryChanged: (String) -> Unit,
    val onSubmitSearch: () -> Unit,
    val onDismissStatus: () -> Unit,
    val onNavigateToBreadcrumb: (Int) -> Unit = {},
)

@Composable
fun SourcesScreen(
    state: SourcesUiState,
    callbacks: SourcesScreenCallbacks,
    modifier: Modifier = Modifier,
    showBackButton: Boolean = true,
) {
    val spacing = LocalReaderSpacing.current
    val snackbarHostState = remember { SnackbarHostState() }
    var showAddProfileDialog by remember { mutableStateOf(false) }
    var editingProfile by remember { mutableStateOf<SourceProfile?>(null) }

    LaunchedEffect(state.statusMessage) {
        val message = state.statusMessage ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(message)
        callbacks.onDismissStatus()
    }

    val title = state.currentPage?.title ?: state.activeProfile?.name ?: stringResource(UiR.string.remote_sources)

    Scaffold(
        modifier = modifier,
        snackbarHost = { QuietSnackbarHost(snackbarHostState) },
        topBar = {
            ReaderTopBar(
                title = title,
                navigationIcon = {
                    if (showBackButton || state.activeProfile != null) {
                        IconButton(onClick = callbacks.onBack) {
                            Icon(Lucide.ArrowLeft, contentDescription = stringResource(UiR.string.action_back))
                        }
                    }
                },
                actions = {
                    if (state.activeProfile == null) {
                        IconButton(onClick = { showAddProfileDialog = true }) {
                            Icon(Lucide.Plus, contentDescription = stringResource(UiR.string.sources_add))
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
            if (state.activeProfile == null) {
                if (state.profiles.isEmpty()) {
                    EmptyStateView(
                        title = stringResource(UiR.string.sources_empty),
                        actionLabel = stringResource(UiR.string.sources_add),
                        onAction = { showAddProfileDialog = true },
                    )
                } else {
                    LazyColumn(
                        contentPadding = PaddingValues(spacing.md),
                        verticalArrangement = Arrangement.spacedBy(spacing.xs),
                    ) {
                        items(state.profiles, key = { it.id }) { profile ->
                            ElevatedCard(
                                modifier =
                                    Modifier
                                        .fillMaxWidth()
                                        .clickable { callbacks.onOpenProfile(profile) },
                            ) {
                                Row(
                                    modifier =
                                        Modifier
                                            .fillMaxWidth()
                                            .padding(spacing.md),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = profile.name,
                                            style = MaterialTheme.typography.titleMedium,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                        Text(
                                            text = "${sourceTypeLabel(profile.type)} · ${profile.hostOrUrl}",
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                    IconButton(onClick = { editingProfile = profile }) {
                                        Icon(Lucide.Pencil, contentDescription = stringResource(UiR.string.sources_edit))
                                    }
                                    IconButton(onClick = { callbacks.onDeleteProfile(profile.id) }) {
                                        Icon(Lucide.Trash2, contentDescription = stringResource(UiR.string.sources_delete))
                                    }
                                }
                            }
                        }
                    }
                }
            } else {
                Row(
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .padding(horizontal = spacing.md, vertical = spacing.xs),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(spacing.xs),
                ) {
                    QuietSearchBox(
                        value = state.searchQuery,
                        onValueChange = callbacks.onSearchQueryChanged,
                        placeholder = stringResource(UiR.string.sources_search_catalog),
                        onSearch = callbacks.onSubmitSearch,
                        modifier = Modifier.weight(1f),
                    )
                    IconButton(onClick = callbacks.onSubmitSearch) {
                        Icon(Lucide.Search, contentDescription = stringResource(UiR.string.sources_search_catalog))
                    }
                }

                if (state.activeProfile.type == SourceType.WEBDAV || state.activeProfile.type == SourceType.SMB) {
                    if (state.navigationStack.isNotEmpty()) {
                        FolderBreadcrumbBar(
                            navigationStack = state.navigationStack,
                            onSelectBreadcrumb = callbacks.onNavigateToBreadcrumb,
                        )
                    }
                }

                when {
                    state.isLoading -> LoadingStateView(stringResource(UiR.string.sources_loading_catalog))
                    state.errorMessage != null ->
                        ErrorStateView(
                            message = state.errorMessage,
                            retryLabel = stringResource(UiR.string.action_retry),
                            onRetry = callbacks.onSubmitSearch,
                        )
                    state.currentPage == null || state.currentPage.entries.isEmpty() -> {
                        EmptyStateView(title = stringResource(UiR.string.sources_no_items))
                    }
                    else -> {
                        val activeProfile = state.activeProfile
                        LazyColumn(
                            contentPadding = PaddingValues(spacing.md),
                            verticalArrangement = Arrangement.spacedBy(spacing.xs),
                        ) {
                            items(state.currentPage.entries, key = { it.id }) { entry ->
                                val status =
                                    if (entry.kind == RemoteEntryKind.BOOK) {
                                        val bookId =
                                            BookIdentity.generateId(
                                                sourceType = activeProfile.type.toBookSourceType(),
                                                sourceUri = entry.pathOrUrl,
                                                remotePath = entry.pathOrUrl,
                                                sourceProfileId = activeProfile.id,
                                            )
                                        state.downloadStatuses[bookId]
                                    } else {
                                        null
                                    }
                                RemoteEntryRow(
                                    entry = entry,
                                    downloadStatus = status,
                                    onClick = { callbacks.onOpenEntry(entry) },
                                    onPause = { status?.let { callbacks.onPauseDownload(it.bookId) } },
                                    onCancel = { status?.let { callbacks.onCancelDownload(it.bookId) } },
                                )
                            }
                            if (state.currentPage.nextPageUrl != null) {
                                item(key = "next_page") {
                                    Button(
                                        onClick = callbacks.onLoadNextPage,
                                        modifier = Modifier.fillMaxWidth(),
                                    ) {
                                        Text(stringResource(UiR.string.sources_load_next_page))
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showAddProfileDialog || editingProfile != null) {
        val target = editingProfile
        SourceProfileDialog(
            existing = target,
            onDismiss = {
                showAddProfileDialog = false
                editingProfile = null
            },
            onSave = { name, type, host, share, user, pass ->
                val targetId = target?.id
                showAddProfileDialog = false
                editingProfile = null
                callbacks.onSaveProfile(targetId, name, type, host, share, user, pass)
            },
        )
    }
}

@Composable
private fun RemoteEntryRow(
    entry: RemoteEntry,
    downloadStatus: EntryDownloadStatus?,
    onClick: () -> Unit,
    onPause: () -> Unit,
    onCancel: () -> Unit,
) {
    val spacing = LocalReaderSpacing.current
    ElevatedCard(
        modifier =
            Modifier
                .fillMaxWidth()
                .clickable(onClick = onClick),
    ) {
        Column(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .padding(spacing.sm),
            verticalArrangement = Arrangement.spacedBy(spacing.xs),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(spacing.sm),
            ) {
                Icon(
                    imageVector =
                        when (entry.kind) {
                            RemoteEntryKind.DIRECTORY, RemoteEntryKind.OPDS_FEED -> Lucide.Folder
                            RemoteEntryKind.BOOK -> Lucide.Book
                        },
                    contentDescription = null,
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = entry.title,
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (entry.author.isNotBlank()) {
                        Text(
                            text = entry.author,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                if (entry.kind == RemoteEntryKind.BOOK) {
                    when (downloadStatus?.state) {
                        DownloadState.LOCAL -> {
                            Icon(Lucide.CircleCheck, contentDescription = stringResource(UiR.string.sources_downloaded))
                        }
                        DownloadState.DOWNLOADING, DownloadState.QUEUED -> {
                            IconButton(onClick = onPause) {
                                Icon(Lucide.Pause, contentDescription = stringResource(UiR.string.sources_pause_download))
                            }
                            IconButton(onClick = onCancel) {
                                Icon(Lucide.X, contentDescription = stringResource(UiR.string.sources_cancel_download))
                            }
                        }
                        else -> {
                            Icon(Lucide.Download, contentDescription = stringResource(UiR.string.sources_download_book))
                        }
                    }
                }
            }
            if (downloadStatus != null &&
                (downloadStatus.state == DownloadState.DOWNLOADING || downloadStatus.state == DownloadState.QUEUED)
            ) {
                val percent = (downloadStatus.progress * PERCENT_SCALE).roundToInt().coerceIn(0, PERCENT_SCALE)
                LinearProgressIndicator(
                    progress = { downloadStatus.progress.coerceIn(0f, 1f) },
                    modifier = Modifier.fillMaxWidth(),
                )
                Text(
                    text =
                        if (downloadStatus.state == DownloadState.QUEUED) {
                            stringResource(UiR.string.sources_queued_download)
                        } else {
                            stringResource(UiR.string.sources_downloading_pct, percent)
                        },
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SourceProfileDialog(
    existing: SourceProfile?,
    onDismiss: () -> Unit,
    onSave: (String, SourceType, String, String?, String, String?) -> Unit,
) {
    var name by remember(existing) { mutableStateOf(existing?.name.orEmpty()) }
    var type by remember(existing) { mutableStateOf(existing?.type ?: SourceType.OPDS_1_2) }
    var hostOrUrl by remember(existing) { mutableStateOf(existing?.hostOrUrl.orEmpty()) }
    var shareName by remember(existing) { mutableStateOf(existing?.shareName.orEmpty()) }
    var username by remember(existing) { mutableStateOf(existing?.username.orEmpty()) }
    var password by remember(existing) { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(if (existing != null) UiR.string.sources_edit_remote else UiR.string.sources_add_remote)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(LocalReaderSpacing.current.xs)) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(LocalReaderSpacing.current.xs),
                    verticalArrangement = Arrangement.spacedBy(LocalReaderSpacing.current.xs),
                ) {
                    SourceType.entries.forEach { option ->
                        QuietChoicePill(
                            label = sourceTypeLabel(option),
                            selected = type == option,
                            onClick = { type = option },
                        )
                    }
                }
                QuietTextInput(
                    value = name,
                    onValueChange = { name = it },
                    label = stringResource(UiR.string.label_name),
                    singleLine = true,
                )
                QuietTextInput(
                    value = hostOrUrl,
                    onValueChange = { hostOrUrl = it },
                    label =
                        stringResource(
                            when (type) {
                                SourceType.SMB -> UiR.string.sources_smb_host
                                SourceType.WEBDAV -> UiR.string.sources_webdav_url
                                SourceType.OPDS_1_2,
                                SourceType.OPDS_2_0,
                                SourceType.CALIBRE,
                                -> UiR.string.sources_catalog_url
                            },
                        ),
                    singleLine = true,
                )
                if (type == SourceType.SMB) {
                    QuietTextInput(
                        value = shareName,
                        onValueChange = { shareName = it },
                        label = stringResource(UiR.string.sources_share_name),
                        singleLine = true,
                    )
                }
                QuietTextInput(
                    value = username,
                    onValueChange = { username = it },
                    label = stringResource(UiR.string.sources_username_opt),
                    singleLine = true,
                )
                QuietTextInput(
                    value = password,
                    onValueChange = { password = it },
                    label =
                        stringResource(
                            if (existing?.hasStoredPassword == true) {
                                UiR.string.sources_password_keep
                            } else {
                                UiR.string.sources_password_opt
                            },
                        ),
                    visualTransformation = PasswordVisualTransformation(),
                    singleLine = true,
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    if (name.isNotBlank() && hostOrUrl.isNotBlank()) {
                        onSave(
                            name,
                            type,
                            hostOrUrl,
                            shareName.takeIf { it.isNotBlank() },
                            username,
                            password.takeIf { it.isNotEmpty() },
                        )
                    }
                },
                enabled = name.isNotBlank() && hostOrUrl.isNotBlank(),
            ) {
                Text(stringResource(UiR.string.action_save))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(UiR.string.action_cancel)) }
        },
    )
}

@Composable
private fun FolderBreadcrumbBar(
    navigationStack: List<String>,
    onSelectBreadcrumb: (Int) -> Unit,
) {
    val spacing = LocalReaderSpacing.current
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = spacing.md, vertical = spacing.xs),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(spacing.xs),
    ) {
        Text(
            text = stringResource(UiR.string.sources_breadcrumb_root),
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.clickable { onSelectBreadcrumb(-1) },
        )
        navigationStack.forEachIndexed { index, pathOrUrl ->
            val isLast = index == navigationStack.lastIndex
            Icon(
                imageVector = Lucide.ChevronRight,
                contentDescription = null,
                modifier = Modifier.size(BREADCRUMB_ICON_SIZE.dp),
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                text = breadcrumbLabel(pathOrUrl),
                style = MaterialTheme.typography.labelLarge,
                color =
                    if (isLast) {
                        MaterialTheme.colorScheme.onSurface
                    } else {
                        MaterialTheme.colorScheme.primary
                    },
                modifier =
                    if (isLast) {
                        Modifier
                    } else {
                        Modifier.clickable { onSelectBreadcrumb(index) }
                    },
            )
        }
    }
}

@Composable
private fun sourceTypeLabel(type: SourceType): String =
    stringResource(
        when (type) {
            SourceType.SMB -> UiR.string.sources_type_smb
            SourceType.OPDS_1_2 -> UiR.string.sources_type_opds_1_2
            SourceType.OPDS_2_0 -> UiR.string.sources_type_opds_2_0
            SourceType.CALIBRE -> UiR.string.sources_type_calibre
            SourceType.WEBDAV -> UiR.string.sources_type_webdav
        },
    )

private fun breadcrumbLabel(pathOrUrl: String): String {
    val normalized =
        pathOrUrl
            .replace('\\', '/')
            .substringBefore('#')
            .substringBefore('?')
            .trimEnd('/')
    val segment = normalized.substringAfterLast('/')
    return runCatching { URLDecoder.decode(segment.replace("+", "%2B"), Charsets.UTF_8.name()) }
        .getOrDefault(segment)
        .ifBlank { pathOrUrl }
}

private const val BREADCRUMB_ICON_SIZE = 14
private const val PERCENT_SCALE = 100
