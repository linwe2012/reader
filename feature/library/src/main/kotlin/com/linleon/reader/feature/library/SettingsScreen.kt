package com.linleon.reader.feature.library

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.linleon.reader.core.ui.components.ReaderTopBar
import com.linleon.reader.core.ui.theme.LocalReaderSpacing
import com.linleon.reader.core.ui.R as UiR

/** Dedicated full-screen Settings page replacing the cramped popup dialog. */
@Composable
fun SettingsScreen(
    selectedLanguageTag: String,
    bookCount: Int,
    folderCount: Int,
    updateState: UpdateCheckUiState,
    onBack: () -> Unit,
    onOpenFileScan: () -> Unit,
    onSelectLanguage: (String) -> Unit,
    onToggleAutoCheckUpdates: (Boolean) -> Unit,
    onCheckForUpdates: () -> Unit,
    onOpenUpdateUrl: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val spacing = LocalReaderSpacing.current
    Scaffold(
        modifier = modifier,
        topBar = {
            ReaderTopBar(
                title = stringResource(UiR.string.settings_and_updates),
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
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
                    .padding(horizontal = spacing.md, vertical = spacing.sm),
            verticalArrangement = Arrangement.spacedBy(spacing.sm),
        ) {
            SettingsSectionLabel("Library & scanning")
            Row(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .clickable(onClick = onOpenFileScan)
                        .padding(vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    Icons.Default.FolderOpen,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                )
                Column(modifier = Modifier.weight(1f).padding(horizontal = 12.dp)) {
                    Text("File scan", style = MaterialTheme.typography.bodyLarge)
                    Text(
                        text = "$bookCount books · Downloads + $folderCount added folder${if (folderCount == 1) "" else "s"}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Icon(
                    Icons.AutoMirrored.Filled.KeyboardArrowRight,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            HorizontalDivider()
            SettingsSectionLabel(stringResource(UiR.string.interface_language))
            Row(
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                for ((tag, label) in SUPPORTED_APP_LANGUAGES) {
                    FilterChip(
                        selected = selectedLanguageTag == tag,
                        onClick = { onSelectLanguage(tag) },
                        label = { Text(label) },
                    )
                }
            }
            Text(
                text = "Book text, reading position, and speech voice stay unchanged.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            HorizontalDivider()
            SettingsSectionLabel("Updates")
            Text(
                text = "Installed version: v${updateState.currentVersion}",
                style = MaterialTheme.typography.bodyLarge,
            )
            Row(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .clickable { onToggleAutoCheckUpdates(!updateState.autoCheckEnabled) }
                        .padding(vertical = 6.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
                    Text("Check automatically on startup", style = MaterialTheme.typography.bodyLarge)
                    Text(
                        text = "Checks GitHub Releases only; sends no reading data",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Switch(
                    checked = updateState.autoCheckEnabled,
                    onCheckedChange = onToggleAutoCheckUpdates,
                )
            }
            OutlinedButton(
                onClick = onCheckForUpdates,
                enabled = !updateState.isChecking,
            ) {
                Text(if (updateState.isChecking) "Checking…" else stringResource(UiR.string.check_for_updates))
            }
            updateState.statusMessage?.let { message ->
                Text(
                    text = message,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            val update = updateState.availableUpdate
            if (update != null) {
                Spacer(Modifier.height(4.dp))
                Text(
                    text = "${update.title} (v${update.version})",
                    style = MaterialTheme.typography.titleMedium,
                )
                if (update.notes.isNotBlank()) {
                    Text(
                        text = update.notes.take(MAX_NOTES_LEN),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    val asset = updateState.recommendedAsset
                    if (asset != null) {
                        Button(onClick = { onOpenUpdateUrl(asset.downloadUrl) }) {
                            Text("Download APK")
                        }
                    }
                    if (update.htmlUrl.isNotBlank()) {
                        TextButton(onClick = { onOpenUpdateUrl(update.htmlUrl) }) {
                            Text("Release page")
                        }
                    }
                }
            }

            HorizontalDivider()
            SettingsSectionLabel("About")
            Text("Reader v${updateState.currentVersion}", style = MaterialTheme.typography.bodyLarge)
            Text(
                text = "Your books, bookmarks, and notes stay locally on your device.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(spacing.lg))
        }
    }
}

@Composable
private fun SettingsSectionLabel(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(top = 8.dp),
    )
}

private const val MAX_NOTES_LEN = 360
