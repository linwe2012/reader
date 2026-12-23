package com.linleon.reader.feature.library

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.linleon.reader.model.AppReleaseAsset
import com.linleon.reader.model.AppUpdateInfo
import com.linleon.reader.core.ui.R as UiR

/** App-level language options (Phase 11). Empty tag follows the device language. */
val SUPPORTED_APP_LANGUAGES: List<Pair<String, String>> =
    listOf(
        "" to "System",
        "en" to "English",
        "zh-CN" to "中文",
        "es" to "Español",
        "ja" to "日本語",
        "fr" to "Français",
    )

/** UI state for the Check for updates section. */
data class UpdateCheckUiState(
    val currentVersion: String = "0.1.0",
    val isChecking: Boolean = false,
    val autoCheckEnabled: Boolean = false,
    val availableUpdate: AppUpdateInfo? = null,
    val recommendedAsset: AppReleaseAsset? = null,
    val statusMessage: String? = null,
)

@Composable
fun AppSettingsDialog(
    selectedLanguageTag: String,
    updateState: UpdateCheckUiState,
    onSelectLanguage: (String) -> Unit,
    onToggleAutoCheckUpdates: (Boolean) -> Unit,
    onCheckForUpdates: () -> Unit,
    onOpenUpdateUrl: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(UiR.string.settings_and_updates)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(stringResource(UiR.string.interface_language), style = MaterialTheme.typography.titleSmall)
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

                Text(
                    text = "Updates (installed v${updateState.currentVersion})",
                    style = MaterialTheme.typography.titleSmall,
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("Check automatically on startup", style = MaterialTheme.typography.bodyMedium)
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
                    Text(
                        text = "${update.title} (v${update.version})",
                        style = MaterialTheme.typography.labelLarge,
                    )
                    if (update.notes.isNotBlank()) {
                        Text(
                            text = update.notes.take(MAX_RELEASE_NOTES_CHARS),
                            style = MaterialTheme.typography.bodySmall,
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
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("Close") }
        },
    )
}

private const val MAX_RELEASE_NOTES_CHARS = 240
