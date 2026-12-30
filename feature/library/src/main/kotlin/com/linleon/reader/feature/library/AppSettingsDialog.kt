package com.linleon.reader.feature.library

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.linleon.reader.core.ui.components.QuietAlertDialog
import com.linleon.reader.core.ui.components.QuietChoicePill
import com.linleon.reader.core.ui.components.QuietSoftSwitch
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
    val isDebugBuild: Boolean = false,
    val isChecking: Boolean = false,
    val autoCheckEnabled: Boolean = false,
    val includeBetaUpdates: Boolean = false,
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
    onToggleIncludeBetaUpdates: (Boolean) -> Unit = {},
    onCheckForUpdates: () -> Unit,
    onOpenUpdateUrl: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    QuietAlertDialog(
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
                        val displayLabel =
                            if (tag.isEmpty()) stringResource(UiR.string.reader_theme_system) else label
                        QuietChoicePill(
                            label = displayLabel,
                            selected = selectedLanguageTag == tag,
                            onClick = { onSelectLanguage(tag) },
                        )
                    }
                }
                Text(
                    text = stringResource(UiR.string.settings_language_note),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )

                HorizontalDivider()

                Text(
                    text = stringResource(UiR.string.updates_section_installed, updateState.currentVersion),
                    style = MaterialTheme.typography.titleSmall,
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(stringResource(UiR.string.updates_auto_check), style = MaterialTheme.typography.bodyMedium)
                    QuietSoftSwitch(
                        checked = updateState.autoCheckEnabled,
                        onCheckedChange = onToggleAutoCheckUpdates,
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(stringResource(UiR.string.updates_include_beta), style = MaterialTheme.typography.bodyMedium)
                    QuietSoftSwitch(
                        checked = updateState.includeBetaUpdates,
                        onCheckedChange = onToggleIncludeBetaUpdates,
                    )
                }
                OutlinedButton(
                    onClick = onCheckForUpdates,
                    enabled = !updateState.isChecking,
                ) {
                    Text(
                        if (updateState.isChecking) {
                            stringResource(UiR.string.about_checking)
                        } else {
                            stringResource(UiR.string.check_for_updates)
                        },
                    )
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
                        text = "${update.title} (v${update.displayVersion})",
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
                                Text(stringResource(UiR.string.updates_download_apk))
                            }
                        }
                        if (update.htmlUrl.isNotBlank()) {
                            TextButton(onClick = { onOpenUpdateUrl(update.htmlUrl) }) {
                                Text(stringResource(UiR.string.about_release_page))
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(UiR.string.action_close)) }
        },
    )
}

private const val MAX_RELEASE_NOTES_CHARS = 240
