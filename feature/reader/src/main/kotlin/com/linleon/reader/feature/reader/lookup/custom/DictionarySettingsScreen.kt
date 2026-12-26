package com.linleon.reader.feature.reader.lookup.custom

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.composables.icons.lucide.ArrowLeft
import com.composables.icons.lucide.Languages
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Trash2
import com.composables.icons.lucide.Upload
import com.linleon.reader.core.ui.components.QuietGroupCard
import com.linleon.reader.core.ui.components.QuietHairlineDivider
import com.linleon.reader.core.ui.components.QuietSnackbarHost
import com.linleon.reader.core.ui.components.QuietSoftSwitch
import com.linleon.reader.core.ui.components.ReaderBackButton
import com.linleon.reader.core.ui.components.ReaderTopBar
import com.linleon.reader.core.ui.theme.LocalReaderSpacing
import com.linleon.reader.core.ui.theme.QuietReaderPalettes
import com.linleon.reader.model.DictionaryPackSummary
import kotlinx.coroutines.launch
import com.linleon.reader.core.ui.R as UiR

/**
 * Dictionary Management settings screen for inspecting built-in and user-imported custom
 * dictionary packs (`.json` / `.json.gz`), toggling each pack on/off, importing new packs,
 * and removing imported packs.
 */
@Composable
fun DictionarySettingsScreen(
    languageTag: String,
    disabledPackIds: Set<String>,
    onTogglePackEnabled: (packId: String, enabled: Boolean) -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val spacing = LocalReaderSpacing.current
    val snackbarHostState = remember { SnackbarHostState() }
    val registryState by CustomDictionaryStore.state.collectAsStateWithLifecycle()
    var pendingDeletePack by remember { mutableStateOf<DictionaryPackSummary?>(null) }

    val chrome =
        QuietReaderPalettes.deriveChrome(
            bg = MaterialTheme.colorScheme.background,
            ink = MaterialTheme.colorScheme.onBackground,
            accent = MaterialTheme.colorScheme.primary,
        )

    LaunchedEffect(context) {
        CustomDictionaryStore.preload(context)
    }
    LaunchedEffect(disabledPackIds) {
        CustomDictionaryStore.setDisabledPackIds(disabledPackIds)
    }

    val importSuccessTemplate = stringResource(UiR.string.dict_import_success)
    val importErrorTemplate = stringResource(UiR.string.dict_import_failed)
    val removedMessage = stringResource(UiR.string.dict_removed)

    val importLauncher =
        rememberLauncherForActivityResult(
            contract = ActivityResultContracts.OpenDocument(),
        ) { uri ->
            if (uri != null) {
                scope.launch {
                    val result =
                        runCatching {
                            context.contentResolver.openInputStream(uri)?.use { stream ->
                                CustomDictionaryStore.importPackFromStream(context, stream).getOrThrow()
                            } ?: error("Unable to open selected file")
                        }
                    result
                        .onSuccess { pack ->
                            snackbarHostState.showSnackbar(
                                importSuccessTemplate.format(pack.name.resolve(languageTag), pack.entries.size),
                            )
                        }.onFailure { err ->
                            snackbarHostState.showSnackbar(
                                importErrorTemplate.format(err.message ?: err::class.simpleName.orEmpty()),
                            )
                        }
                }
            }
        }

    Scaffold(
        modifier = modifier,
        containerColor = MaterialTheme.colorScheme.background,
        snackbarHost = { QuietSnackbarHost(snackbarHostState) },
        topBar = {
            ReaderTopBar(
                title = stringResource(UiR.string.dict_manage_title),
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
            )
        },
    ) { innerPadding ->
        Column(
            modifier =
                Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = spacing.md, vertical = spacing.xs),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            // Summary + Import action
            QuietGroupCard(chrome = chrome) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Box(
                        modifier =
                            Modifier
                                .size(38.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(chrome.accentSoft),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            Lucide.Languages,
                            contentDescription = null,
                            tint = chrome.accent,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        val total = registryState.packs.size
                        val active = registryState.packs.count { it.packId !in disabledPackIds }
                        Text(
                            text = stringResource(UiR.string.dict_active_summary, active, total),
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = chrome.ink,
                        )
                        Text(
                            text =
                                stringResource(
                                    UiR.string.dict_entries_aliases_summary,
                                    registryState.entryCount,
                                    registryState.aliasCount,
                                ),
                            style = MaterialTheme.typography.bodySmall,
                            color = chrome.inkMuted,
                        )
                    }
                }
                Button(
                    onClick = {
                        importLauncher.launch(
                            arrayOf("application/json", "application/gzip", "application/octet-stream", "*/*"),
                        )
                    },
                    shape = RoundedCornerShape(12.dp),
                    colors =
                        ButtonDefaults.buttonColors(
                            containerColor = chrome.accent,
                            contentColor = Color.White,
                        ),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Icon(Lucide.Upload, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(UiR.string.dict_import_action))
                }
            }

            // Installed dictionaries
            Text(
                text = stringResource(UiR.string.dict_installed_section),
                style = MaterialTheme.typography.labelMedium,
                color = chrome.inkMuted,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.padding(horizontal = 4.dp),
            )

            QuietGroupCard(chrome = chrome) {
                if (registryState.packs.isEmpty()) {
                    Text(
                        text = stringResource(UiR.string.dict_empty),
                        style = MaterialTheme.typography.bodyMedium,
                        color = chrome.inkMuted,
                        modifier = Modifier.padding(vertical = 8.dp),
                    )
                } else {
                    registryState.packs.forEachIndexed { index, pack ->
                        if (index > 0) QuietHairlineDivider(chrome)
                        val isEnabled = pack.packId !in disabledPackIds
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    Text(
                                        text = pack.name.resolve(languageTag),
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = FontWeight.Medium,
                                        color = if (isEnabled) chrome.ink else chrome.inkMuted,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f, fill = false),
                                    )
                                    Box(
                                        modifier =
                                            Modifier
                                                .clip(RoundedCornerShape(6.dp))
                                                .background(if (pack.isBundled) chrome.accentSoft else chrome.card)
                                                .padding(horizontal = 6.dp, vertical = 2.dp),
                                    ) {
                                        Text(
                                            text =
                                                stringResource(
                                                    if (pack.isBundled) {
                                                        UiR.string.dict_badge_bundled
                                                    } else {
                                                        UiR.string.dict_badge_imported
                                                    },
                                                ),
                                            style = MaterialTheme.typography.labelSmall,
                                            color = if (pack.isBundled) chrome.accent else chrome.inkMuted,
                                        )
                                    }
                                }
                                Text(
                                    text =
                                        stringResource(
                                            UiR.string.dict_pack_meta,
                                            pack.domain,
                                            pack.entryCount,
                                        ),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = chrome.inkMuted,
                                )
                            }
                            if (!pack.isBundled) {
                                IconButton(
                                    onClick = { pendingDeletePack = pack },
                                    modifier = Modifier.size(34.dp),
                                ) {
                                    Icon(
                                        Lucide.Trash2,
                                        contentDescription = stringResource(UiR.string.action_remove),
                                        tint = chrome.inkMuted,
                                        modifier = Modifier.size(16.dp),
                                    )
                                }
                            }
                            QuietSoftSwitch(
                                checked = isEnabled,
                                onCheckedChange = { checked -> onTogglePackEnabled(pack.packId, checked) },
                                chrome = chrome,
                            )
                        }
                    }
                }
            }

            // Format hint
            QuietGroupCard(chrome = chrome) {
                Text(
                    text = stringResource(UiR.string.dict_format_hint_title),
                    style = MaterialTheme.typography.titleSmall,
                    color = chrome.ink,
                )
                Text(
                    text = stringResource(UiR.string.dict_format_hint_body),
                    style = MaterialTheme.typography.bodySmall,
                    color = chrome.inkMuted,
                )
            }
            Spacer(Modifier.height(spacing.md))
        }
    }

    val toDelete = pendingDeletePack
    if (toDelete != null) {
        AlertDialog(
            onDismissRequest = { pendingDeletePack = null },
            containerColor = chrome.surface,
            title = { Text(stringResource(UiR.string.dict_remove_title), color = chrome.ink) },
            text = {
                Text(
                    text = stringResource(UiR.string.dict_remove_body, toDelete.name.resolve(languageTag)),
                    color = chrome.inkMuted,
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        pendingDeletePack = null
                        scope.launch {
                            CustomDictionaryStore.deleteImportedPack(context, toDelete.packId)
                            onTogglePackEnabled(toDelete.packId, true)
                            snackbarHostState.showSnackbar(removedMessage)
                        }
                    },
                ) {
                    Text(stringResource(UiR.string.action_remove), color = chrome.accent)
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingDeletePack = null }) {
                    Text(stringResource(UiR.string.action_cancel), color = chrome.inkMuted)
                }
            },
        )
    }
}
