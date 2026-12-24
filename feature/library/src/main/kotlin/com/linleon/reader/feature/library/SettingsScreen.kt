package com.linleon.reader.feature.library

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.composables.icons.lucide.ArrowLeft
import com.composables.icons.lucide.BookOpen
import com.composables.icons.lucide.Check
import com.composables.icons.lucide.ChevronRight
import com.composables.icons.lucide.FolderOpen
import com.composables.icons.lucide.Info
import com.composables.icons.lucide.LayoutGrid
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Maximize2
import com.composables.icons.lucide.Monitor
import com.composables.icons.lucide.Moon
import com.composables.icons.lucide.Sun
import com.composables.icons.lucide.Volume2
import com.linleon.reader.core.ui.components.ReaderTopBar
import com.linleon.reader.core.ui.theme.LocalReaderSpacing
import com.linleon.reader.core.ui.theme.QuietReaderPalettes
import com.linleon.reader.model.AppThemeMode
import com.linleon.reader.model.ReaderSettings
import com.linleon.reader.model.ReaderThemePreset
import com.linleon.reader.core.ui.R as UiR

/**
 * Quiet Reader Settings page built around grouped warm-paper cards, restrained mineral accents,
 * and quick access to default reading paper presets, reading behavior, scanning, and updates.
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
    showBackButton: Boolean = true,
) {
    val spacing = LocalReaderSpacing.current
    var showAboutDialog by remember { mutableStateOf(false) }
    val hasUpdate = updateState.availableUpdate != null

    Scaffold(
        modifier = modifier,
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            ReaderTopBar(
                title = stringResource(UiR.string.settings_and_updates),
                navigationIcon = {
                    if (showBackButton) {
                        IconButton(onClick = onBack) {
                            Icon(Lucide.ArrowLeft, contentDescription = "Back")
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
            verticalArrangement = Arrangement.spacedBy(spacing.sm),
        ) {
            SettingsSectionLabel("Appearance & Palette")
            AppearancePaletteCard(
                settings = settings,
                accentColorHex = accentColorHex,
                onUpdateAccentColor = onUpdateAccentColor,
                onUpdateSettings = onUpdateSettings,
            )

            SettingsSectionLabel("Reading")
            QuietSettingsCard {
                QuietSettingsToggleRow(
                    icon = Lucide.Maximize2,
                    title = "Full-screen mode",
                    subtitle = "Hide status and navigation bars while reading",
                    checked = settings.fullScreenMode,
                    onCheckedChange = { enabled -> onUpdateSettings { it.copy(fullScreenMode = enabled) } },
                )
                CardRowDivider()
                QuietSettingsToggleRow(
                    icon = Lucide.BookOpen,
                    title = "Open last book on launch",
                    subtitle = "Resume your most recently read book automatically",
                    checked = settings.openLastBookOnLaunch,
                    onCheckedChange = { enabled -> onUpdateSettings { it.copy(openLastBookOnLaunch = enabled) } },
                )
                CardRowDivider()
                QuietSettingsToggleRow(
                    icon = Lucide.Sun,
                    title = stringResource(UiR.string.keep_screen_on_10m),
                    subtitle = "Prevent screen sleep while reading a book",
                    checked = settings.keepScreenOnWhileReading,
                    onCheckedChange = { enabled -> onUpdateSettings { it.copy(keepScreenOnWhileReading = enabled) } },
                )
                CardRowDivider()
                QuietSettingsToggleRow(
                    icon = Lucide.Volume2,
                    title = "Multilingual TTS mode",
                    subtitle = "Auto-detect Chinese, English, Japanese, and Korean per sentence",
                    checked = settings.ttsMultilingualMode,
                    onCheckedChange = { enabled -> onUpdateSettings { it.copy(ttsMultilingualMode = enabled) } },
                )
                CardRowDivider()
                QuietSettingsNavRow(
                    icon = Lucide.Volume2,
                    title = "System TTS engine settings",
                    subtitle = "Choose Speech Services by Google or voice packs",
                    onClick = onOpenTtsSettings,
                )
            }

            SettingsSectionLabel("Library & Scanning")
            QuietSettingsCard {
                QuietSettingsNavRow(
                    icon = Lucide.FolderOpen,
                    title = "File scan",
                    subtitle = "$bookCount books · Downloads + $folderCount added folder${if (folderCount == 1) "" else "s"}",
                    onClick = onOpenFileScan,
                )
            }

            SettingsSectionLabel(stringResource(UiR.string.interface_language))
            QuietSettingsCard {
                Column(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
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
                }
            }

            SettingsSectionLabel("About")
            QuietSettingsCard {
                Row(
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .clickable { showAboutDialog = true }
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    SettingsIconBadge(Lucide.Info)
                    Column(modifier = Modifier.weight(1f).padding(horizontal = 12.dp)) {
                        Text("Reader v${updateState.currentVersion}", style = MaterialTheme.typography.bodyLarge)
                        Text(
                            text =
                                if (hasUpdate) {
                                    "Update available: v${updateState.availableUpdate.version}"
                                } else {
                                    "Version info & software updates"
                                },
                            style = MaterialTheme.typography.bodySmall,
                            color = if (hasUpdate) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    if (hasUpdate) {
                        Box(
                            modifier =
                                Modifier
                                    .size(22.dp)
                                    .clip(CircleShape)
                                    .background(MaterialTheme.colorScheme.error),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = "!",
                                color = MaterialTheme.colorScheme.onError,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Bold,
                            )
                        }
                        Spacer(Modifier.width(6.dp))
                    }
                    Icon(
                        Lucide.ChevronRight,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            Text(
                text = "Your books, bookmarks, and notes stay locally on your device.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 4.dp),
            )
            Spacer(Modifier.height(spacing.lg))
        }
    }

    if (showAboutDialog) {
        AboutAndUpdatesDialog(
            updateState = updateState,
            onToggleAutoCheckUpdates = onToggleAutoCheckUpdates,
            onCheckForUpdates = onCheckForUpdates,
            onOpenUpdateUrl = onOpenUpdateUrl,
            onDismiss = { showAboutDialog = false },
        )
    }
}

@Composable
private fun AppearancePaletteCard(
    settings: ReaderSettings,
    accentColorHex: String?,
    onUpdateAccentColor: (String?) -> Unit,
    onUpdateSettings: ((ReaderSettings) -> ReaderSettings) -> Unit,
) {
    var hexInput by remember(accentColorHex) { mutableStateOf(accentColorHex.orEmpty()) }
    QuietSettingsCard {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            // Segmented app theme mode selector (System / Light / Dark)
            Text("Theme mode", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurface)
            ThemeModeSegmentedControl(
                selected = settings.appThemeMode,
                onSelect = { mode -> onUpdateSettings { it.copy(appThemeMode = mode) } },
            )

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

            // Quiet Reader default reading paper presets (3-swatch capsules)
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Default reading paper", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurface)
                Text(
                    text = "Restrained paper, ink, and mineral presets shared with the reader sheet",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    items(QuietReaderPalettes.readingPresets, key = { it.id }) { preset ->
                        val isActive =
                            !settings.followSystemTheme &&
                                settings.themePreset == ReaderThemePreset.CUSTOM &&
                                settings.customBackgroundHex.equals(preset.backgroundHex, ignoreCase = true) &&
                                settings.customTextHex.equals(preset.textHex, ignoreCase = true)
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color =
                                if (isActive) {
                                    MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)
                                } else {
                                    MaterialTheme.colorScheme.surfaceContainerLow
                                },
                            modifier =
                                Modifier
                                    .border(
                                        width = if (isActive) 1.5.dp else 1.dp,
                                        color =
                                            if (isActive) {
                                                MaterialTheme.colorScheme.primary
                                            } else {
                                                MaterialTheme.colorScheme.outlineVariant
                                            },
                                        shape = RoundedCornerShape(14.dp),
                                    ).clickable {
                                        onUpdateSettings {
                                            it.copy(
                                                themePreset = ReaderThemePreset.CUSTOM,
                                                followSystemTheme = false,
                                                customBackgroundHex = preset.backgroundHex,
                                                customTextHex = preset.textHex,
                                                activeCustomPresetId = null,
                                            )
                                        }
                                    },
                        ) {
                            Column(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                    SwatchPillDot(preset.backgroundHex)
                                    SwatchPillDot(preset.accentHex)
                                    SwatchPillDot(preset.textHex)
                                }
                                Text(
                                    text = preset.name,
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                }
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

            // Restrained mineral accent swatches
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Mineral accent", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurface)
                LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp),
                ) {
                    items(QuietReaderPalettes.mineralAccents, key = { it.label }) { swatch ->
                        val isSelected =
                            if (swatch.hex == null) {
                                accentColorHex.isNullOrBlank()
                            } else {
                                swatch.hex.equals(accentColorHex, ignoreCase = true)
                            }
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            modifier =
                                Modifier
                                    .clip(RoundedCornerShape(10.dp))
                                    .clickable {
                                        hexInput = swatch.hex.orEmpty()
                                        onUpdateAccentColor(swatch.hex)
                                    }.padding(horizontal = 2.dp, vertical = 2.dp),
                        ) {
                            Box(
                                modifier =
                                    Modifier
                                        .size(36.dp)
                                        .clip(CircleShape)
                                        .background(swatch.previewColor)
                                        .border(
                                            width = if (isSelected) 2.5.dp else 1.dp,
                                            color =
                                                if (isSelected) {
                                                    MaterialTheme.colorScheme.onSurface
                                                } else {
                                                    MaterialTheme.colorScheme.outlineVariant
                                                },
                                            shape = CircleShape,
                                        ),
                                contentAlignment = Alignment.Center,
                            ) {
                                if (isSelected) {
                                    val luma =
                                        0.299f * swatch.previewColor.red +
                                            0.587f * swatch.previewColor.green +
                                            0.114f * swatch.previewColor.blue
                                    Icon(
                                        Lucide.Check,
                                        contentDescription = swatch.label,
                                        tint = if (luma > 0.55f) Color(0xFF1F2428) else Color(0xFFFAF7F2),
                                        modifier = Modifier.size(16.dp),
                                    )
                                }
                            }
                            Spacer(Modifier.height(4.dp))
                            Text(
                                text = swatch.label,
                                style = MaterialTheme.typography.labelSmall,
                                color =
                                    if (isSelected) {
                                        MaterialTheme.colorScheme.onSurface
                                    } else {
                                        MaterialTheme.colorScheme.onSurfaceVariant
                                    },
                                maxLines = 1,
                            )
                        }
                    }
                }
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    OutlinedTextField(
                        value = hexInput,
                        onValueChange = { raw ->
                            hexInput = raw
                            if (ReaderSettings.isValidHexColor(raw)) {
                                onUpdateAccentColor(raw.trim().uppercase())
                            }
                        },
                        label = { Text("Custom accent hex") },
                        placeholder = { Text("#5E6D75") },
                        singleLine = true,
                        modifier = Modifier.weight(1f),
                    )
                    if (!accentColorHex.isNullOrBlank()) {
                        TextButton(
                            onClick = {
                                hexInput = ""
                                onUpdateAccentColor(null)
                            },
                        ) {
                            Text("Reset")
                        }
                    }
                }
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

            // Front-page bottom tab bar customization
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .clickable {
                                onUpdateSettings { it.copy(showLibraryBottomBar = !settings.showLibraryBottomBar) }
                            }.padding(vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    SettingsIconBadge(Lucide.LayoutGrid)
                    Column(modifier = Modifier.weight(1f).padding(horizontal = 12.dp)) {
                        Text(
                            text = "Front-page bottom bar",
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        Text(
                            text = "Show quick navigation tabs on the Library screen",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Switch(
                        checked = settings.showLibraryBottomBar,
                        onCheckedChange = { enabled -> onUpdateSettings { it.copy(showLibraryBottomBar = enabled) } },
                    )
                }
                if (settings.showLibraryBottomBar) {
                    Row(
                        modifier =
                            Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        val barOptions =
                            listOf(
                                "collections" to "Collections",
                                "sources" to "Sources",
                                "settings" to "Settings",
                            )
                        for ((key, label) in barOptions) {
                            val active = key in settings.libraryBarItems
                            FilterChip(
                                selected = active,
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
                                label = { Text(label) },
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ThemeModeSegmentedControl(
    selected: AppThemeMode,
    onSelect: (AppThemeMode) -> Unit,
) {
    val modes =
        listOf(
            Triple(AppThemeMode.SYSTEM, "System", Lucide.Monitor),
            Triple(AppThemeMode.LIGHT, "Light", Lucide.Sun),
            Triple(AppThemeMode.DARK, "Dark", Lucide.Moon),
        )
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        modifier =
            Modifier
                .fillMaxWidth()
                .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(14.dp)),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(4.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            for ((mode, label, icon) in modes) {
                val active = selected == mode
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = if (active) MaterialTheme.colorScheme.surface else Color.Transparent,
                    shadowElevation = if (active) 1.dp else 0.dp,
                    modifier =
                        Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(10.dp))
                            .clickable { onSelect(mode) },
                ) {
                    Row(
                        modifier = Modifier.padding(vertical = 8.dp),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            icon,
                            contentDescription = null,
                            modifier = Modifier.size(15.dp),
                            tint =
                                if (active) {
                                    MaterialTheme.colorScheme.onSurface
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                },
                        )
                        Spacer(Modifier.width(5.dp))
                        Text(
                            text = label,
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium,
                            color =
                                if (active) {
                                    MaterialTheme.colorScheme.onSurface
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SwatchPillDot(hex: String) {
    Box(
        modifier =
            Modifier
                .width(20.dp)
                .height(10.dp)
                .clip(RoundedCornerShape(999.dp))
                .background(QuietReaderPalettes.parseHexColor(hex))
                .border(0.75.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(999.dp)),
    )
}

@Composable
private fun QuietSettingsCard(content: @Composable ColumnScope.() -> Unit) {
    Surface(
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surface,
        contentColor = MaterialTheme.colorScheme.onSurface,
        tonalElevation = 0.dp,
        modifier =
            Modifier
                .fillMaxWidth()
                .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(20.dp)),
    ) {
        Column(modifier = Modifier.fillMaxWidth(), content = content)
    }
}

@Composable
private fun CardRowDivider() {
    HorizontalDivider(
        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.75f),
        modifier = Modifier.padding(horizontal = 14.dp),
    )
}

@Composable
private fun SettingsIconBadge(icon: ImageVector) {
    Box(
        modifier =
            Modifier
                .size(36.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(MaterialTheme.colorScheme.surfaceVariant),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            icon,
            contentDescription = null,
            modifier = Modifier.size(18.dp),
            tint = MaterialTheme.colorScheme.primary,
        )
    }
}

@Composable
private fun QuietSettingsToggleRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .clickable { onCheckedChange(!checked) }
                .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        SettingsIconBadge(icon)
        Column(modifier = Modifier.weight(1f).padding(horizontal = 12.dp)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

@Composable
private fun QuietSettingsNavRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    onClick: () -> Unit,
) {
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .clickable(onClick = onClick)
                .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        SettingsIconBadge(icon)
        Column(modifier = Modifier.weight(1f).padding(horizontal = 12.dp)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Icon(
            Lucide.ChevronRight,
            contentDescription = null,
            modifier = Modifier.size(18.dp),
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun AboutAndUpdatesDialog(
    updateState: UpdateCheckUiState,
    onToggleAutoCheckUpdates: (Boolean) -> Unit,
    onCheckForUpdates: () -> Unit,
    onOpenUpdateUrl: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val update = updateState.availableUpdate
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surface,
        title = {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text("About Reader")
                if (update != null) {
                    Box(
                        modifier =
                            Modifier
                                .size(20.dp)
                                .clip(CircleShape)
                                .background(MaterialTheme.colorScheme.error),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = "!",
                            color = MaterialTheme.colorScheme.onError,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                }
            }
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = "Installed version: v${updateState.currentVersion}",
                    style = MaterialTheme.typography.bodyMedium,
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
                        Text("Check updates on startup", style = MaterialTheme.typography.bodyMedium)
                        Text(
                            text = "Checks GitHub Releases only",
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
                    modifier = Modifier.fillMaxWidth(),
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
                if (update != null) {
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    Text(
                        text = "New version: ${update.title} (v${update.version})",
                        style = MaterialTheme.typography.titleSmall,
                    )
                    if (update.notes.isNotBlank()) {
                        Text(
                            text = update.notes.take(MAX_NOTES_LEN),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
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
private fun SettingsSectionLabel(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(start = 4.dp, top = 6.dp),
    )
}

private const val MAX_NOTES_LEN = 360
