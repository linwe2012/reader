package com.linleon.reader.feature.library

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.composables.icons.lucide.ArrowLeft
import com.composables.icons.lucide.Download
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Upload
import com.linleon.reader.core.ui.components.QuietGroupCard
import com.linleon.reader.core.ui.components.QuietHairlineDivider
import com.linleon.reader.core.ui.components.ReaderBackButton
import com.linleon.reader.core.ui.components.ReaderTopBar
import com.linleon.reader.core.ui.theme.LocalReaderSpacing
import com.linleon.reader.core.ui.theme.QuietChromeTokens
import com.linleon.reader.core.ui.theme.QuietReaderPalettes
import com.linleon.reader.core.ui.R as UiR

/**
 * Layer-2 Backup & Restore screen showing a local data overview (books, folders, saved themes)
 * and JSON export / import actions.
 */
@Composable
fun BackupRestoreScreen(
    bookCount: Int,
    folderCount: Int,
    savedThemeCount: Int,
    onBack: () -> Unit,
    onExportBackup: () -> Unit,
    onImportBackup: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val spacing = LocalReaderSpacing.current
    val chrome =
        QuietReaderPalettes.deriveChrome(
            bg = MaterialTheme.colorScheme.background,
            ink = MaterialTheme.colorScheme.onBackground,
            accent = MaterialTheme.colorScheme.primary,
        )

    Scaffold(
        modifier = modifier,
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            ReaderTopBar(
                title = stringResource(UiR.string.settings_backup_restore),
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
            QuietGroupCard(chrome = chrome) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = stringResource(UiR.string.backup_local_overview_title),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Medium,
                        color = chrome.ink,
                    )
                    Box(
                        modifier =
                            Modifier
                                .clip(CircleShape)
                                .background(chrome.accentSoft)
                                .border(1.dp, chrome.borderSubtle, CircleShape)
                                .padding(horizontal = 8.dp, vertical = 3.dp),
                    ) {
                        Text(
                            text = stringResource(UiR.string.backup_local_only_badge),
                            color = chrome.accent,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Medium,
                        )
                    }
                }
                Text(
                    text = stringResource(UiR.string.backup_overview_desc),
                    style = MaterialTheme.typography.bodySmall,
                    color = chrome.inkMuted,
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    BackupStatTile(
                        value = bookCount.toString(),
                        label = stringResource(UiR.string.backup_stat_books),
                        chrome = chrome,
                        modifier = Modifier.weight(1f),
                    )
                    BackupStatTile(
                        value = folderCount.toString(),
                        label = stringResource(UiR.string.backup_stat_folders),
                        chrome = chrome,
                        modifier = Modifier.weight(1f),
                    )
                    BackupStatTile(
                        value = savedThemeCount.toString(),
                        label = stringResource(UiR.string.backup_stat_themes),
                        chrome = chrome,
                        modifier = Modifier.weight(1f),
                    )
                }
            }

            SettingsSectionLabel(stringResource(UiR.string.backup_actions_section), chrome)
            QuietGroupCard(chrome = chrome) {
                QuietSettingsNavRow(
                    icon = Lucide.Download,
                    title = stringResource(UiR.string.settings_export_backup),
                    subtitle = stringResource(UiR.string.settings_export_backup_sub),
                    chrome = chrome,
                    onClick = onExportBackup,
                )
                QuietHairlineDivider(chrome)
                QuietSettingsNavRow(
                    icon = Lucide.Upload,
                    title = stringResource(UiR.string.settings_import_backup),
                    subtitle = stringResource(UiR.string.settings_import_backup_sub),
                    chrome = chrome,
                    onClick = onImportBackup,
                )
            }
            Text(
                text = stringResource(UiR.string.settings_privacy_note),
                style = MaterialTheme.typography.bodySmall,
                color = chrome.inkMuted,
                modifier = Modifier.padding(horizontal = 4.dp),
            )
            Spacer(Modifier.height(spacing.lg))
        }
    }
}

@Composable
private fun BackupStatTile(
    value: String,
    label: String,
    chrome: QuietChromeTokens,
    modifier: Modifier = Modifier,
) {
    val shape = RoundedCornerShape(12.dp)
    Column(
        modifier =
            modifier
                .clip(shape)
                .background(chrome.card)
                .border(1.dp, chrome.borderSubtle, shape)
                .padding(horizontal = 8.dp, vertical = 10.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Text(
            text = value,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
            color = chrome.ink,
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = chrome.inkMuted,
            maxLines = 1,
        )
    }
}
