package com.linleon.reader.feature.library

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.composables.icons.lucide.ArrowLeft
import com.composables.icons.lucide.BookOpen
import com.composables.icons.lucide.CircleCheck
import com.composables.icons.lucide.Download
import com.composables.icons.lucide.ExternalLink
import com.composables.icons.lucide.FileText
import com.composables.icons.lucide.Info
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.RefreshCw
import com.composables.icons.lucide.ShieldCheck
import com.linleon.reader.core.ui.components.QuietGroupCard
import com.linleon.reader.core.ui.components.QuietHairlineDivider
import com.linleon.reader.core.ui.components.QuietSwitchRow
import com.linleon.reader.core.ui.components.ReaderBackButton
import com.linleon.reader.core.ui.components.ReaderTopBar
import com.linleon.reader.core.ui.components.quietCardRowHighlight
import com.linleon.reader.core.ui.theme.LocalReaderSpacing
import com.linleon.reader.core.ui.theme.QuietChromeTokens
import com.linleon.reader.core.ui.theme.QuietReaderPalettes
import com.linleon.reader.core.ui.R as UiR

/**
 * Full-screen Quiet Reader About & Software Updates page reachable from Settings.
 */
@Composable
fun AboutScreen(
    bookCount: Int,
    folderCount: Int,
    savedThemeCount: Int,
    updateState: UpdateCheckUiState,
    onBack: () -> Unit,
    onToggleAutoCheckUpdates: (Boolean) -> Unit,
    onCheckForUpdates: () -> Unit,
    onOpenUpdateUrl: (String) -> Unit,
    modifier: Modifier = Modifier,
    developerOptionsEnabled: Boolean = false,
    onToggleDeveloperOptions: (Boolean) -> Unit = {},
    appIconPreview: (@Composable (aliasSuffix: String, modifier: Modifier) -> Unit)? = null,
) {
    val spacing = LocalReaderSpacing.current
    val context = LocalContext.current
    val activeIconAlias = remember(context) { currentAppIconAlias(context) }
    val chrome =
        QuietReaderPalettes.deriveChrome(
            bg = MaterialTheme.colorScheme.background,
            ink = MaterialTheme.colorScheme.onBackground,
            accent = MaterialTheme.colorScheme.primary,
        )
    val update = updateState.availableUpdate
    val hasUpdate = update != null

    Scaffold(
        modifier = modifier,
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            ReaderTopBar(
                title = stringResource(UiR.string.about_reader_title),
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
            // Editorial hero header
            QuietGroupCard(chrome = chrome) {
                Column(
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .padding(vertical = 12.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Box(
                        modifier =
                            Modifier
                                .size(76.dp)
                                .clip(RoundedCornerShape(20.dp))
                                .background(chrome.card),
                        contentAlignment = Alignment.Center,
                    ) {
                        if (appIconPreview != null) {
                            appIconPreview(activeIconAlias, Modifier.fillMaxSize())
                        } else {
                            Icon(
                                imageVector = Lucide.BookOpen,
                                contentDescription = null,
                                tint = chrome.accent,
                                modifier = Modifier.size(34.dp),
                            )
                        }
                    }

                    Text(
                        text = "Reader", // i18n-ignore
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = chrome.ink,
                    )

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Box(
                            modifier =
                                Modifier
                                    .clip(CircleShape)
                                    .background(chrome.accentSoft)
                                    .padding(horizontal = 12.dp, vertical = 4.dp),
                        ) {
                            Text(
                                text = "v${updateState.currentVersion}", // i18n-ignore
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = chrome.accent,
                            )
                        }
                        if (updateState.isDebugBuild) {
                            DebugBuildBadge()
                        }
                        if (hasUpdate) {
                            UpdateReminderBadge(chrome = chrome)
                        }
                    }

                    Text(
                        text = stringResource(UiR.string.about_tagline),
                        style = MaterialTheme.typography.bodySmall,
                        color = chrome.inkMuted,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.padding(horizontal = 12.dp),
                    )
                }

                QuietHairlineDivider(chrome)

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    AboutStatTile(
                        value = bookCount.toString(),
                        label = stringResource(UiR.string.backup_stat_books),
                        chrome = chrome,
                        modifier = Modifier.weight(1f),
                    )
                    AboutStatTile(
                        value = folderCount.toString(),
                        label = stringResource(UiR.string.backup_stat_folders),
                        chrome = chrome,
                        modifier = Modifier.weight(1f),
                    )
                    AboutStatTile(
                        value = savedThemeCount.toString(),
                        label = stringResource(UiR.string.backup_stat_themes),
                        chrome = chrome,
                        modifier = Modifier.weight(1f),
                    )
                }
            }

            // Software updates card
            SettingsSectionLabel(stringResource(UiR.string.about_section_updates), chrome)
            QuietGroupCard(chrome = chrome) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    SettingsIconBadge(
                        icon =
                            when {
                                updateState.isChecking -> Lucide.RefreshCw
                                hasUpdate -> Lucide.Download
                                else -> Lucide.CircleCheck
                            },
                        chrome = chrome,
                    )
                    Column(modifier = Modifier.weight(1f).padding(start = 12.dp)) {
                        Text(
                            text =
                                when {
                                    updateState.isChecking -> stringResource(UiR.string.about_checking)
                                    hasUpdate ->
                                        stringResource(
                                            UiR.string.settings_update_available,
                                            update.version,
                                        )
                                    else -> stringResource(UiR.string.about_up_to_date)
                                },
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.Medium,
                            color = if (hasUpdate) chrome.accent else chrome.ink,
                        )
                        Text(
                            text =
                                updateState.statusMessage
                                    ?: stringResource(UiR.string.about_installed_version, updateState.currentVersion),
                            style = MaterialTheme.typography.bodySmall,
                            color = chrome.inkMuted,
                        )
                    }
                }

                QuietHairlineDivider(chrome)

                QuietSwitchRow(
                    title = stringResource(UiR.string.about_auto_check),
                    subtitle = stringResource(UiR.string.about_auto_check_sub),
                    checked = updateState.autoCheckEnabled,
                    onCheckedChange = onToggleAutoCheckUpdates,
                    chrome = chrome,
                )

                Spacer(Modifier.height(2.dp))

                // Borderless tonal action button
                Box(
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(chrome.card)
                            .clickable(enabled = !updateState.isChecking, onClick = onCheckForUpdates)
                            .padding(vertical = 12.dp, horizontal = 16.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        if (updateState.isChecking) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(16.dp),
                                strokeWidth = 2.dp,
                                color = chrome.accent,
                            )
                        } else {
                            Icon(
                                imageVector = Lucide.RefreshCw,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp),
                                tint = chrome.accent,
                            )
                        }
                        Text(
                            text =
                                if (updateState.isChecking) {
                                    stringResource(UiR.string.about_checking)
                                } else {
                                    stringResource(UiR.string.check_for_updates)
                                },
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.Medium,
                            color = if (updateState.isChecking) chrome.inkMuted else chrome.ink,
                        )
                    }
                }

                if (update != null) {
                    QuietHairlineDivider(chrome)

                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Text(
                            text = stringResource(UiR.string.about_new_version, update.title, update.version),
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = chrome.ink,
                        )
                        if (update.notes.isNotBlank()) {
                            Column(
                                modifier =
                                    Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(12.dp))
                                        .background(chrome.card)
                                        .padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                Text(
                                    text = stringResource(UiR.string.about_release_notes),
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    color = chrome.inkMuted,
                                )
                                Text(
                                    text = update.notes.take(ABOUT_MAX_NOTES_LEN),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = chrome.ink,
                                    lineHeight = 18.sp,
                                )
                            }
                        }
                        val asset = updateState.recommendedAsset
                        if (asset != null) {
                            Button(
                                onClick = { onOpenUpdateUrl(asset.downloadUrl) },
                                shape = RoundedCornerShape(12.dp),
                                colors =
                                    ButtonDefaults.buttonColors(
                                        containerColor = chrome.accent,
                                        contentColor = chrome.surface,
                                    ),
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Icon(
                                    imageVector = Lucide.Download,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp),
                                )
                                Spacer(Modifier.width(8.dp))
                                Text(stringResource(UiR.string.about_install_latest_update, update.version))
                            }
                        }
                        if (update.htmlUrl.isNotBlank()) {
                            Row(
                                modifier =
                                    Modifier
                                        .fillMaxWidth()
                                        .quietCardRowHighlight(
                                            chrome = chrome,
                                            onClick = { onOpenUpdateUrl(update.htmlUrl) },
                                        ).padding(vertical = 2.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Text(
                                    text = stringResource(UiR.string.about_release_page),
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.Medium,
                                    color = chrome.accent,
                                )
                                Icon(
                                    imageVector = Lucide.ExternalLink,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp),
                                    tint = chrome.accent,
                                )
                            }
                        }
                    }
                }
            }

            // Details card
            SettingsSectionLabel(stringResource(UiR.string.about_section_details), chrome)
            QuietGroupCard(chrome = chrome) {
                AboutInfoRow(
                    icon = Lucide.FileText,
                    title = stringResource(UiR.string.label_formats),
                    subtitle = stringResource(UiR.string.about_formats_value),
                    chrome = chrome,
                )
                QuietHairlineDivider(chrome)
                AboutInfoRow(
                    icon = Lucide.ShieldCheck,
                    title = stringResource(UiR.string.about_privacy_title),
                    subtitle = stringResource(UiR.string.settings_privacy_note),
                    chrome = chrome,
                )
                QuietHairlineDivider(chrome)
                AboutInfoRow(
                    icon = Lucide.Info,
                    title = stringResource(UiR.string.about_version_label),
                    subtitle =
                        if (updateState.isDebugBuild) {
                            "v${updateState.currentVersion} · Debug" // i18n-ignore
                        } else {
                            "v${updateState.currentVersion}" // i18n-ignore
                        },
                    chrome = chrome,
                )
            }

            // Developer options card
            SettingsSectionLabel(stringResource(UiR.string.about_section_developer), chrome)
            QuietGroupCard(chrome = chrome) {
                QuietSwitchRow(
                    title = stringResource(UiR.string.about_developer_options),
                    subtitle = stringResource(UiR.string.about_developer_options_sub),
                    checked = developerOptionsEnabled,
                    onCheckedChange = onToggleDeveloperOptions,
                    chrome = chrome,
                )
            }

            Spacer(Modifier.height(spacing.lg))
        }
    }
}

@Composable
private fun AboutStatTile(
    value: String,
    label: String,
    chrome: QuietChromeTokens,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier =
            modifier
                .clip(RoundedCornerShape(12.dp))
                .background(chrome.card)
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

@Composable
private fun AboutInfoRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    chrome: QuietChromeTokens,
) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        SettingsIconBadge(icon, chrome)
        Column(modifier = Modifier.weight(1f).padding(start = 12.dp)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium,
                color = chrome.ink,
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = chrome.inkMuted,
            )
        }
    }
}

private const val ABOUT_MAX_NOTES_LEN = 600
