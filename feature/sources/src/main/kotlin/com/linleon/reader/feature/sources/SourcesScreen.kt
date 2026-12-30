package com.linleon.reader.feature.sources

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Button
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.ScaffoldDefaults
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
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
import com.linleon.reader.core.ui.components.LocalFloatingBottomBarClearance
import com.linleon.reader.core.ui.components.QuietAlertDialog
import com.linleon.reader.core.ui.components.QuietChoicePill
import com.linleon.reader.core.ui.components.QuietSearchBox
import com.linleon.reader.core.ui.components.QuietSnackbarHost
import com.linleon.reader.core.ui.components.QuietTextInput
import com.linleon.reader.core.ui.components.ReaderTopBar
import com.linleon.reader.core.ui.theme.LocalReaderSpacing
import com.linleon.reader.model.BookFormat
import com.linleon.reader.model.BookId
import com.linleon.reader.model.BookIdentity
import com.linleon.reader.model.DownloadState
import com.linleon.reader.model.PublicOpdsCatalog
import com.linleon.reader.model.PublicOpdsCatalogs
import com.linleon.reader.model.RemoteEntry
import com.linleon.reader.model.RemoteEntryKind
import com.linleon.reader.model.SourceProfile
import com.linleon.reader.model.SourceType
import java.net.URLDecoder
import java.text.DateFormat
import java.util.Date
import java.util.Locale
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
    val onOpenPublicCatalog: (PublicOpdsCatalog) -> Unit = {},
)

@Composable
fun SourcesScreen(
    state: SourcesUiState,
    callbacks: SourcesScreenCallbacks,
    modifier: Modifier = Modifier,
    showBackButton: Boolean = true,
    showTopBar: Boolean = true,
    addProfileRequestId: Int = 0,
) {
    val spacing = LocalReaderSpacing.current
    val snackbarHostState = remember { SnackbarHostState() }
    var showAddProfileDialog by remember { mutableStateOf(false) }
    var editingProfile by remember { mutableStateOf<SourceProfile?>(null) }

    LaunchedEffect(addProfileRequestId) {
        if (addProfileRequestId > 0) {
            showAddProfileDialog = true
        }
    }

    LaunchedEffect(state.statusMessage) {
        val message = state.statusMessage ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(message)
        callbacks.onDismissStatus()
    }

    val title = state.currentPage?.title ?: state.activeProfile?.name ?: stringResource(UiR.string.remote_sources)

    Scaffold(
        modifier = modifier,
        containerColor = MaterialTheme.colorScheme.background,
        contentWindowInsets = if (showTopBar) ScaffoldDefaults.contentWindowInsets else WindowInsets(0),
        snackbarHost = { QuietSnackbarHost(snackbarHostState) },
        topBar = {
            if (showTopBar) {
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
            }
        },
    ) { innerPadding ->
        Column(
            modifier =
                Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
        ) {
            val floatingBarClearance = LocalFloatingBottomBarClearance.current
            if (state.activeProfile == null) {
                LazyColumn(
                    contentPadding =
                        PaddingValues(
                            start = spacing.md,
                            top = spacing.md,
                            end = spacing.md,
                            bottom = spacing.md + floatingBarClearance,
                        ),
                    verticalArrangement = Arrangement.spacedBy(spacing.xs),
                ) {
                    item(key = "your_sources_header") {
                        Text(
                            text = stringResource(UiR.string.sources_your_sources),
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp),
                        )
                    }
                    if (state.profiles.isEmpty()) {
                        item(key = "empty_sources_hint") {
                            ElevatedCard(modifier = Modifier.fillMaxWidth()) {
                                Row(
                                    modifier = Modifier.fillMaxWidth().padding(spacing.md),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(spacing.sm),
                                ) {
                                    Text(
                                        text = stringResource(UiR.string.sources_empty),
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.weight(1f),
                                    )
                                    TextButton(onClick = { showAddProfileDialog = true }) {
                                        Text(stringResource(UiR.string.sources_add))
                                    }
                                }
                            }
                        }
                    } else {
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
                    item(key = "public_catalogs_header") {
                        Column(
                            modifier = Modifier.padding(start = 4.dp, end = 4.dp, top = spacing.md, bottom = 2.dp),
                            verticalArrangement = Arrangement.spacedBy(2.dp),
                        ) {
                            Text(
                                text = stringResource(UiR.string.sources_public_catalogs),
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                fontWeight = FontWeight.SemiBold,
                            )
                            Text(
                                text = stringResource(UiR.string.sources_public_catalogs_sub),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                    items(PublicOpdsCatalogs.items, key = { it.id }) { catalog ->
                        val isAdded =
                            remember(state.profiles, catalog) {
                                PublicOpdsCatalogs.findMatchingProfile(state.profiles, catalog) != null
                            }
                        ElevatedCard(
                            modifier =
                                Modifier
                                    .fillMaxWidth()
                                    .clickable { callbacks.onOpenPublicCatalog(catalog) },
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(spacing.md),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(spacing.sm),
                            ) {
                                Column(
                                    modifier = Modifier.weight(1f),
                                    verticalArrangement = Arrangement.spacedBy(3.dp),
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    ) {
                                        Text(
                                            text = catalog.name,
                                            style = MaterialTheme.typography.titleMedium,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f, fill = false),
                                        )
                                        Box(
                                            modifier =
                                                Modifier
                                                    .clip(CircleShape)
                                                    .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.14f))
                                                    .padding(horizontal = 7.dp, vertical = 2.dp),
                                        ) {
                                            Text(
                                                text = "${catalog.languageCode} · ${sourceTypeLabel(catalog.type)}",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.primary,
                                            )
                                        }
                                    }
                                    Text(
                                        text = catalog.description,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                                TextButton(onClick = { callbacks.onOpenPublicCatalog(catalog) }) {
                                    Text(
                                        text =
                                            stringResource(
                                                if (isAdded) {
                                                    UiR.string.sources_open_action
                                                } else {
                                                    UiR.string.action_add
                                                },
                                            ),
                                    )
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
                        CatalogStatsBar(entries = state.currentPage.entries)
                        LazyColumn(
                            contentPadding =
                                PaddingValues(
                                    start = spacing.md,
                                    top = spacing.xs,
                                    end = spacing.md,
                                    bottom = spacing.md + floatingBarClearance,
                                ),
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
                    val metaParts =
                        remember(entry.format, entry.sizeBytes, entry.lastModifiedEpochMs) {
                            buildList {
                                if (entry.kind == RemoteEntryKind.BOOK) {
                                    entry.format?.let { fmt ->
                                        add(if (fmt == BookFormat.MARKDOWN) "MD" else fmt.name)
                                    }
                                }
                                if (entry.sizeBytes > 0L) {
                                    add(formatFileSizeBytes(entry.sizeBytes))
                                }
                                if (entry.lastModifiedEpochMs > 0L) {
                                    add(formatEntryModifiedDate(entry.lastModifiedEpochMs))
                                }
                            }
                        }
                    if (metaParts.isNotEmpty()) {
                        Text(
                            text = metaParts.joinToString(" · "),
                            style = MaterialTheme.typography.labelSmall,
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

    QuietAlertDialog(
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

@Composable
private fun CatalogStatsBar(entries: List<RemoteEntry>) {
    val spacing = LocalReaderSpacing.current
    val bookCount = remember(entries) { entries.count { it.kind == RemoteEntryKind.BOOK } }
    val folderCount = remember(entries) { entries.size - bookCount }
    val totalSizeBytes = remember(entries) { entries.sumOf { it.sizeBytes.coerceAtLeast(0L) } }
    val itemsLabel = stringResource(UiR.string.sources_stats_items, entries.size)
    val booksLabel = stringResource(UiR.string.sources_stats_books, bookCount)
    val foldersLabel = stringResource(UiR.string.sources_stats_folders, folderCount)
    val parts =
        buildList {
            add(itemsLabel)
            if (folderCount > 0) add(foldersLabel)
            if (bookCount > 0) add(booksLabel)
            if (totalSizeBytes > 0L) add(formatFileSizeBytes(totalSizeBytes))
        }
    Text(
        text = parts.joinToString(" · "),
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier =
            Modifier
                .fillMaxWidth()
                .padding(horizontal = spacing.md, vertical = 2.dp),
    )
}

internal fun formatFileSizeBytes(bytes: Long): String {
    if (bytes <= 0L) return "0 B"
    val units = arrayOf("B", "KB", "MB", "GB", "TB")
    var value = bytes.toDouble()
    var unitIdx = 0
    while (value >= BYTES_PER_UNIT && unitIdx < units.lastIndex) {
        value /= BYTES_PER_UNIT
        unitIdx += 1
    }
    return if (unitIdx == 0) {
        "${value.toLong()} ${units[unitIdx]}"
    } else {
        String.format(Locale.getDefault(), "%.1f %s", value, units[unitIdx])
    }
}

internal fun formatEntryModifiedDate(epochMs: Long): String =
    runCatching {
        DateFormat.getDateInstance(DateFormat.MEDIUM, Locale.getDefault()).format(Date(epochMs))
    }.getOrDefault("")

private const val BREADCRUMB_ICON_SIZE = 14
private const val PERCENT_SCALE = 100
private const val BYTES_PER_UNIT = 1024.0
