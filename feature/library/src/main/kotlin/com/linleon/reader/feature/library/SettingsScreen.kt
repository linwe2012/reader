package com.linleon.reader.feature.library

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.composables.icons.lucide.ArrowLeft
import com.composables.icons.lucide.ChevronRight
import com.composables.icons.lucide.Download
import com.composables.icons.lucide.FolderOpen
import com.composables.icons.lucide.Info
import com.composables.icons.lucide.LayoutGrid
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Palette
import com.composables.icons.lucide.SlidersHorizontal
import com.composables.icons.lucide.Sparkles
import com.composables.icons.lucide.Upload
import com.composables.icons.lucide.Volume2
import com.linleon.reader.core.ui.components.QuietGroupCard
import com.linleon.reader.core.ui.components.QuietHairlineDivider
import com.linleon.reader.core.ui.components.QuietSegmentedControl
import com.linleon.reader.core.ui.components.QuietSoftSwitch
import com.linleon.reader.core.ui.components.QuietSwitchRow
import com.linleon.reader.core.ui.components.QuietThemeSwatchCapsules
import com.linleon.reader.core.ui.components.QuietThinSlider
import com.linleon.reader.core.ui.components.ReaderTopBar
import com.linleon.reader.core.ui.theme.LocalReaderIsDark
import com.linleon.reader.core.ui.theme.LocalReaderSpacing
import com.linleon.reader.core.ui.theme.QuietChromeTokens
import com.linleon.reader.core.ui.theme.QuietReaderPalettes
import com.linleon.reader.core.ui.theme.ReaderThemeResolver
import com.linleon.reader.model.AppThemeMode
import com.linleon.reader.model.ReaderSettings
import kotlin.math.roundToInt
import com.linleon.reader.core.ui.R as UiR

/**
 * Quiet Reader Settings page with grouped cards for Appearance (including secondary
 * Theme Customization Studio), Reading, Library & Scanning, Language, and About & Updates.
 */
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
    accentColorHex: String? = null,
    onUpdateAccentColor: (String?) -> Unit = {},
    settings: ReaderSettings = ReaderSettings(),
    onUpdateSettings: ((ReaderSettings) -> ReaderSettings) -> Unit = {},
    onOpenTtsSettings: () -> Unit = {},
    onOpenLocalAiSettings: () -> Unit = {},
    onOpenThemeStudio: () -> Unit = {},
    onOpenReaderLayoutStudio: () -> Unit = {},
    onOpenGestureStudio: () -> Unit = {},
    onExportBackup: () -> Unit = {},
    onImportBackup: () -> Unit = {},
    showBackButton: Boolean = true,
) {
    val spacing = LocalReaderSpacing.current
    var showAboutDialog by remember { mutableStateOf(false) }
    val hasUpdate = updateState.availableUpdate != null
    val systemDark = LocalReaderIsDark.current
    val resolvedPaper = remember(settings, systemDark) { ReaderThemeResolver.resolve(settings, systemDark) }
    val activeAccentHex = accentColorHex?.takeIf { ReaderSettings.isValidHexColor(it) } ?: "#8C98A0"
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
                title = stringResource(UiR.string.settings_and_updates),
                navigationIcon = {
                    if (showBackButton) {
                        IconButton(onClick = onBack) {
                            Icon(Lucide.ArrowLeft, contentDescription = "Back", tint = chrome.ink)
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
                    .padding(innerPadding)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = spacing.md, vertical = spacing.xs),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            SettingsSectionLabel("Appearance", chrome)
            QuietGroupCard(chrome = chrome) {
                Row(
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .clickable(onClick = onOpenThemeStudio)
                            .padding(vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    SettingsIconBadge(Lucide.Palette, chrome)
                    Column(modifier = Modifier.weight(1f).padding(horizontal = 12.dp)) {
                        Text(
                            text = "Theme customization",
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.Medium,
                            color = chrome.ink,
                        )
                        Text(
                            text = "${resolvedPaper.backgroundHex} · ${settings.backgroundTexture.label}",
                            style = MaterialTheme.typography.bodySmall,
                            color = chrome.inkMuted,
                        )
                    }
                    QuietThemeSwatchCapsules(
                        bgHex = resolvedPaper.backgroundHex,
                        accentHex = activeAccentHex,
                        inkHex = resolvedPaper.textHex,
                        borderColor = chrome.border,
                    )
                    Spacer(Modifier.width(6.dp))
                    Icon(
                        Lucide.ChevronRight,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                        tint = chrome.inkMuted,
                    )
                }
                QuietHairlineDivider(chrome)
                Text("App theme", style = MaterialTheme.typography.titleSmall, color = chrome.ink)
                val modes = listOf(AppThemeMode.SYSTEM, AppThemeMode.LIGHT, AppThemeMode.DARK)
                QuietSegmentedControl(
                    items = listOf("System", "Light", "Dark"),
                    selectedIndex = modes.indexOf(settings.appThemeMode).coerceAtLeast(0),
                    onSelect = { idx -> onUpdateSettings { it.copy(appThemeMode = modes[idx]) } },
                    chrome = chrome,
                )
                QuietHairlineDivider(chrome)
                QuietSwitchRow(
                    title = "Extra dim",
                    subtitle = "Dark screen filter below minimum brightness",
                    checked = settings.extraDimEnabled,
                    onCheckedChange = { enabled -> onUpdateSettings { it.copy(extraDimEnabled = enabled) } },
                    chrome = chrome,
                )
                if (settings.extraDimEnabled) {
                    var dimLevel by remember(settings.sanitizedExtraDimLevel) {
                        mutableFloatStateOf(settings.sanitizedExtraDimLevel)
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "Dim filter strength",
                            style = MaterialTheme.typography.labelMedium,
                            color = chrome.inkMuted,
                        )
                        Text(
                            text = "${(dimLevel * 100f).roundToInt()}%",
                            style = MaterialTheme.typography.labelMedium,
                            color = chrome.inkMuted,
                        )
                    }
                    QuietThinSlider(
                        value = dimLevel,
                        onValueChange = {
                            dimLevel = it
                            onUpdateSettings { current ->
                                current.copy(
                                    extraDimLevel =
                                        it.coerceIn(ReaderSettings.MIN_EXTRA_DIM_LEVEL, ReaderSettings.MAX_EXTRA_DIM_LEVEL),
                                )
                            }
                        },
                        chrome = chrome,
                        valueRange = ReaderSettings.MIN_EXTRA_DIM_LEVEL..ReaderSettings.MAX_EXTRA_DIM_LEVEL,
                    )
                }
                QuietHairlineDivider(chrome)
                QuietSwitchRow(
                    title = "Front-page bottom bar",
                    subtitle = "Show quick navigation tabs on the Library screen",
                    checked = settings.showLibraryBottomBar,
                    onCheckedChange = { enabled -> onUpdateSettings { it.copy(showLibraryBottomBar = enabled) } },
                    chrome = chrome,
                )
                if (settings.showLibraryBottomBar) {
                    Row(
                        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        val barOptions =
                            listOf(
                                "collections" to "Collections",
                                "sources" to "Sources",
                                "settings" to "Settings",
                            )
                        for ((key, label) in barOptions) {
                            val active = key in settings.libraryBarItems
                            QuietSettingsPill(
                                label = label,
                                selected = active,
                                chrome = chrome,
                                onClick = {
                                    onUpdateSettings { current ->
                                        val next =
                                            if (key in current.libraryBarItems) {
                                                current.libraryBarItems - key
                                            } else {
                                                current.libraryBarItems + key
                                            }
                                        current.copy(libraryBarItems = next)
                                    }
                                },
                            )
                        }
                    }
                }
            }

            SettingsSectionLabel("Reading", chrome)
            QuietGroupCard(chrome = chrome) {
                QuietSwitchRow(
                    title = "Full-screen mode",
                    subtitle = "Hide status and navigation bars while reading",
                    checked = settings.fullScreenMode,
                    onCheckedChange = { enabled -> onUpdateSettings { it.copy(fullScreenMode = enabled) } },
                    chrome = chrome,
                )
                QuietHairlineDivider(chrome)
                QuietSwitchRow(
                    title = "Open last book on launch",
                    subtitle = "Resume your most recently read book automatically",
                    checked = settings.openLastBookOnLaunch,
                    onCheckedChange = { enabled -> onUpdateSettings { it.copy(openLastBookOnLaunch = enabled) } },
                    chrome = chrome,
                )
                QuietHairlineDivider(chrome)
                QuietSwitchRow(
                    title = stringResource(UiR.string.keep_screen_on_10m),
                    subtitle = "Prevent screen sleep while reading a book",
                    checked = settings.keepScreenOnWhileReading,
                    onCheckedChange = { enabled -> onUpdateSettings { it.copy(keepScreenOnWhileReading = enabled) } },
                    chrome = chrome,
                )
                QuietHairlineDivider(chrome)
                QuietSettingsNavRow(
                    icon = Lucide.LayoutGrid,
                    title = "Reader layout & bars",
                    subtitle =
                        if (settings.showReaderBottomTabBar) {
                            "Top: ${settings.readerTopBarItems.size} · Bottom: ${settings.readerBottomBarItems.size}"
                        } else {
                            "Bottom bar hidden · items folded into ⋯"
                        },
                    chrome = chrome,
                    onClick = onOpenReaderLayoutStudio,
                )
                QuietHairlineDivider(chrome)
                QuietSettingsNavRow(
                    icon = Lucide.SlidersHorizontal,
                    title = "Gestures & tap zones",
                    subtitle =
                        "${settings.gestureConfig.preset.label} · " +
                            "Left drag: ${settings.gestureConfig.leftEdgeDrag.label}",
                    chrome = chrome,
                    onClick = onOpenGestureStudio,
                )
                QuietHairlineDivider(chrome)
                QuietSettingsNavRow(
                    icon = Lucide.Volume2,
                    title = "Text-to-speech (TTS)",
                    subtitle =
                        "Rate ${"%.2f".format(settings.ttsSpeechRate)}× · " +
                            "${if (settings.ttsMultilingualMode) "Multilingual" else "Single language"} · Voices & timer",
                    chrome = chrome,
                    onClick = onOpenTtsSettings,
                )
                QuietHairlineDivider(chrome)
                QuietSettingsNavRow(
                    icon = Lucide.Sparkles,
                    title = "Local AI model",
                    subtitle = "Backend: ${settings.localAiBackend.label} · Chapter heading detection",
                    chrome = chrome,
                    onClick = onOpenLocalAiSettings,
                )
            }

            SettingsSectionLabel("Library & scanning", chrome)
            QuietGroupCard(chrome = chrome) {
                QuietSwitchRow(
                    title = "Title only in library",
                    subtitle = "Hide author, format, and status badges on book cards",
                    checked = settings.libraryTitleOnly,
                    onCheckedChange = { enabled -> onUpdateSettings { it.copy(libraryTitleOnly = enabled) } },
                    chrome = chrome,
                )
                QuietHairlineDivider(chrome)
                QuietSettingsNavRow(
                    icon = Lucide.FolderOpen,
                    title = "File scan",
                    subtitle = "$bookCount books · Downloads + $folderCount added folder${if (folderCount == 1) "" else "s"}",
                    chrome = chrome,
                    onClick = onOpenFileScan,
                )
            }

            SettingsSectionLabel("Backup & data", chrome)
            QuietGroupCard(chrome = chrome) {
                QuietSettingsNavRow(
                    icon = Lucide.Download,
                    title = "Export data (JSON)",
                    subtitle = "Save settings, collections, progress, bookmarks & rules",
                    chrome = chrome,
                    onClick = onExportBackup,
                )
                QuietHairlineDivider(chrome)
                QuietSettingsNavRow(
                    icon = Lucide.Upload,
                    title = "Import data (JSON)",
                    subtitle = "Restore after reinstalling (re-scan files to relink books)",
                    chrome = chrome,
                    onClick = onImportBackup,
                )
            }

            SettingsSectionLabel(stringResource(UiR.string.interface_language), chrome)
            QuietGroupCard(chrome = chrome) {
                Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    for ((tag, label) in SUPPORTED_APP_LANGUAGES) {
                        QuietSettingsPill(
                            label = label,
                            selected = selectedLanguageTag == tag,
                            chrome = chrome,
                            onClick = { onSelectLanguage(tag) },
                        )
                    }
                }
                Text(
                    text = "Book text, reading position, and speech voice stay unchanged.",
                    style = MaterialTheme.typography.bodySmall,
                    color = chrome.inkMuted,
                )
            }

            SettingsSectionLabel("About", chrome)
            QuietGroupCard(chrome = chrome) {
                Row(
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .clickable { showAboutDialog = true }
                            .padding(vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    SettingsIconBadge(Lucide.Info, chrome)
                    Column(modifier = Modifier.weight(1f).padding(horizontal = 12.dp)) {
                        Text(
                            "Reader v${updateState.currentVersion}",
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.Medium,
                            color = chrome.ink,
                        )
                        Text(
                            text =
                                if (hasUpdate) {
                                    "Update available: v${updateState.availableUpdate.version}"
                                } else {
                                    "Version info & software updates"
                                },
                            style = MaterialTheme.typography.bodySmall,
                            color = if (hasUpdate) chrome.accent else chrome.inkMuted,
                        )
                    }
                    if (hasUpdate) {
                        UpdateReminderBadge(chrome = chrome)
                        Spacer(Modifier.width(8.dp))
                    }
                    Icon(
                        Lucide.ChevronRight,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                        tint = chrome.inkMuted,
                    )
                }
            }
            Text(
                text = "Your books, bookmarks, and notes stay locally on your device.",
                style = MaterialTheme.typography.bodySmall,
                color = chrome.inkMuted,
                modifier = Modifier.padding(horizontal = 4.dp),
            )
            Spacer(Modifier.height(spacing.lg))
        }
    }

    if (showAboutDialog) {
        AboutAndUpdatesDialog(
            updateState = updateState,
            chrome = chrome,
            onToggleAutoCheckUpdates = onToggleAutoCheckUpdates,
            onCheckForUpdates = onCheckForUpdates,
            onOpenUpdateUrl = onOpenUpdateUrl,
            onDismiss = { showAboutDialog = false },
        )
    }
}

@Composable
private fun UpdateReminderBadge(chrome: QuietChromeTokens) {
    Row(
        modifier =
            Modifier
                .clip(CircleShape)
                .background(chrome.accentSoft)
                .border(1.dp, chrome.borderSubtle, CircleShape)
                .padding(horizontal = 8.dp, vertical = 3.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        Box(
            modifier =
                Modifier
                    .size(6.dp)
                    .clip(CircleShape)
                    .background(chrome.accent),
        )
        Text(
            text = "New",
            color = chrome.accent,
            fontSize = 11.sp,
            fontWeight = FontWeight.Medium,
        )
    }
}

@Composable
private fun QuietSettingsPill(
    label: String,
    selected: Boolean,
    chrome: QuietChromeTokens,
    onClick: () -> Unit,
) {
    val shape = RoundedCornerShape(999.dp)
    Box(
        modifier =
            Modifier
                .clip(shape)
                .background(if (selected) chrome.card else Color.Transparent)
                .border(
                    width = if (selected) 1.25.dp else 1.dp,
                    color = if (selected) chrome.accent else chrome.borderSubtle,
                    shape = shape,
                ).clickable(onClick = onClick)
                .padding(horizontal = 12.dp, vertical = 6.dp),
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
            color = if (selected) chrome.ink else chrome.inkMuted,
        )
    }
}

@Composable
private fun SettingsIconBadge(
    icon: ImageVector,
    chrome: QuietChromeTokens,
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
            icon,
            contentDescription = null,
            modifier = Modifier.size(17.dp),
            tint = chrome.accent,
        )
    }
}

@Composable
private fun QuietSettingsNavRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    chrome: QuietChromeTokens,
    onClick: () -> Unit,
) {
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .clickable(onClick = onClick)
                .padding(vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        SettingsIconBadge(icon, chrome)
        Column(modifier = Modifier.weight(1f).padding(horizontal = 12.dp)) {
            Text(title, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium, color = chrome.ink)
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = chrome.inkMuted,
            )
        }
        Icon(
            Lucide.ChevronRight,
            contentDescription = null,
            modifier = Modifier.size(18.dp),
            tint = chrome.inkMuted,
        )
    }
}

@Composable
private fun AboutAndUpdatesDialog(
    updateState: UpdateCheckUiState,
    chrome: QuietChromeTokens,
    onToggleAutoCheckUpdates: (Boolean) -> Unit,
    onCheckForUpdates: () -> Unit,
    onOpenUpdateUrl: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val update = updateState.availableUpdate
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = chrome.surface,
        title = {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text("About Reader", color = chrome.ink)
                if (update != null) {
                    UpdateReminderBadge(chrome = chrome)
                }
            }
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = "Installed version: v${updateState.currentVersion}",
                    style = MaterialTheme.typography.bodyMedium,
                    color = chrome.ink,
                )
                Row(
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .clickable { onToggleAutoCheckUpdates(!updateState.autoCheckEnabled) }
                            .padding(vertical = 2.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f).padding(end = 10.dp)) {
                        Text("Check updates on startup", style = MaterialTheme.typography.bodyMedium, color = chrome.ink)
                        Text(
                            text = "Checks GitHub Releases only",
                            style = MaterialTheme.typography.bodySmall,
                            color = chrome.inkMuted,
                        )
                    }
                    QuietSoftSwitch(
                        checked = updateState.autoCheckEnabled,
                        onCheckedChange = onToggleAutoCheckUpdates,
                        chrome = chrome,
                    )
                }
                OutlinedButton(
                    onClick = onCheckForUpdates,
                    enabled = !updateState.isChecking,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(if (updateState.isChecking) "Checking…" else stringResource(UiR.string.check_for_updates))
                }
                updateState.statusMessage?.let { message ->
                    Text(
                        text = message,
                        style = MaterialTheme.typography.bodySmall,
                        color = chrome.inkMuted,
                    )
                }
                if (update != null) {
                    HorizontalDivider(color = chrome.borderSubtle)
                    Text(
                        text = "New version: ${update.title} (v${update.version})",
                        style = MaterialTheme.typography.titleSmall,
                        color = chrome.ink,
                    )
                    if (update.notes.isNotBlank()) {
                        Text(
                            text = update.notes.take(MAX_NOTES_LEN),
                            style = MaterialTheme.typography.bodySmall,
                            color = chrome.inkMuted,
                        )
                    }
                    val asset = updateState.recommendedAsset
                    if (asset != null) {
                        Button(
                            onClick = { onOpenUpdateUrl(asset.downloadUrl) },
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text("Install latest update (v${update.version})")
                        }
                    }
                    if (update.htmlUrl.isNotBlank()) {
                        TextButton(
                            onClick = { onOpenUpdateUrl(update.htmlUrl) },
                            modifier = Modifier.align(Alignment.End),
                        ) {
                            Text("Release page")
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

@Composable
private fun SettingsSectionLabel(
    text: String,
    chrome: QuietChromeTokens,
) {
    Text(
        text = text,
        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
        color = chrome.inkMuted,
        modifier = Modifier.padding(start = 4.dp, top = 4.dp),
    )
}

private const val MAX_NOTES_LEN = 360
