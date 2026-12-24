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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.composables.icons.lucide.ArrowLeft
import com.composables.icons.lucide.BookOpen
import com.composables.icons.lucide.Check
import com.composables.icons.lucide.ChevronRight
import com.composables.icons.lucide.FolderOpen
import com.composables.icons.lucide.Info
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Maximize2
import com.composables.icons.lucide.Monitor
import com.composables.icons.lucide.Moon
import com.composables.icons.lucide.Sun
import com.composables.icons.lucide.Volume2
import com.linleon.reader.core.ui.components.ReaderTopBar
import com.linleon.reader.core.ui.theme.LocalReaderSpacing
import com.linleon.reader.model.AppThemeMode
import com.linleon.reader.model.ReaderSettings
import com.linleon.reader.core.ui.R as UiR

/** Dedicated full-screen Settings page with Appearance accent picker and About & Updates popup. */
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
) {
    val spacing = LocalReaderSpacing.current
    var showAboutDialog by remember { mutableStateOf(false) }
    var hexInput by remember(accentColorHex) { mutableStateOf(accentColorHex.orEmpty()) }
    val hasUpdate = updateState.availableUpdate != null

    Scaffold(
        modifier = modifier,
        topBar = {
            ReaderTopBar(
                title = stringResource(UiR.string.settings_and_updates),
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Lucide.ArrowLeft, contentDescription = "Back")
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
            SettingsSectionLabel("Reading")
            Row(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .clickable {
                            onUpdateSettings { it.copy(fullScreenMode = !it.fullScreenMode) }
                        }.padding(vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Lucide.Maximize2, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                Column(modifier = Modifier.weight(1f).padding(horizontal = 12.dp)) {
                    Text("Full-screen mode", style = MaterialTheme.typography.bodyLarge)
                    Text(
                        text = "Hide status and navigation bars while reading",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Switch(
                    checked = settings.fullScreenMode,
                    onCheckedChange = { enabled -> onUpdateSettings { it.copy(fullScreenMode = enabled) } },
                )
            }
            Row(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .clickable {
                            onUpdateSettings { it.copy(openLastBookOnLaunch = !it.openLastBookOnLaunch) }
                        }.padding(vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Lucide.BookOpen, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                Column(modifier = Modifier.weight(1f).padding(horizontal = 12.dp)) {
                    Text("Open last book on launch", style = MaterialTheme.typography.bodyLarge)
                    Text(
                        text = "Resume your most recently read book automatically",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Switch(
                    checked = settings.openLastBookOnLaunch,
                    onCheckedChange = { enabled -> onUpdateSettings { it.copy(openLastBookOnLaunch = enabled) } },
                )
            }
            Row(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .clickable {
                            onUpdateSettings { it.copy(keepScreenOnWhileReading = !it.keepScreenOnWhileReading) }
                        }.padding(vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Lucide.Sun, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                Column(modifier = Modifier.weight(1f).padding(horizontal = 12.dp)) {
                    Text("Keep screen on", style = MaterialTheme.typography.bodyLarge)
                    Text(
                        text = "Prevent screen sleep while reading a book",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Switch(
                    checked = settings.keepScreenOnWhileReading,
                    onCheckedChange = { enabled -> onUpdateSettings { it.copy(keepScreenOnWhileReading = enabled) } },
                )
            }
            Row(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .clickable(onClick = onOpenTtsSettings)
                        .padding(vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Lucide.Volume2, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                Column(modifier = Modifier.weight(1f).padding(horizontal = 12.dp)) {
                    Text("Text-to-speech settings", style = MaterialTheme.typography.bodyLarge)
                    Text(
                        text = "Choose Speech Services by Google or voice packs",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Icon(Lucide.ChevronRight, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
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
                    Lucide.FolderOpen,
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
                    Lucide.ChevronRight,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            SettingsSectionLabel("Appearance")
            Text(
                text = "Theme mode",
                style = MaterialTheme.typography.bodyLarge,
            )
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                val modes =
                    listOf(
                        Triple(AppThemeMode.SYSTEM, "System", Lucide.Monitor),
                        Triple(AppThemeMode.LIGHT, "Light", Lucide.Sun),
                        Triple(AppThemeMode.DARK, "Dark", Lucide.Moon),
                    )
                for ((mode, label, icon) in modes) {
                    FilterChip(
                        selected = settings.appThemeMode == mode,
                        onClick = { onUpdateSettings { it.copy(appThemeMode = mode) } },
                        leadingIcon = { Icon(icon, contentDescription = null, modifier = Modifier.size(16.dp)) },
                        label = { Text(label) },
                    )
                }
            }
            Text(
                text = "Accent color",
                style = MaterialTheme.typography.bodyLarge,
            )
            LazyRow(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp),
            ) {
                items(ACCENT_SWATCHES) { swatch ->
                    val isSelected =
                        if (swatch.hex == null) {
                            accentColorHex.isNullOrBlank()
                        } else {
                            swatch.hex.equals(accentColorHex, ignoreCase = true)
                        }
                    Box(
                        modifier =
                            Modifier
                                .size(38.dp)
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
                                ).clickable {
                                    hexInput = swatch.hex.orEmpty()
                                    onUpdateAccentColor(swatch.hex)
                                },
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
                                tint = if (luma > 0.55f) Color(0xFF111113) else Color.White,
                                modifier = Modifier.size(18.dp),
                            )
                        }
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
                    placeholder = { Text("#2563EB") },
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

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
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

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            SettingsSectionLabel("About")
            Row(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .clickable { showAboutDialog = true }
                        .padding(vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    Lucide.Info,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                )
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
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Text(
                text = "Your books, bookmarks, and notes stay locally on your device.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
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
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(top = 8.dp),
    )
}

private data class AccentSwatch(
    val label: String,
    val hex: String?,
    val previewColor: Color,
)

private val ACCENT_SWATCHES =
    listOf(
        AccentSwatch("Default Blue", null, Color(0xFF4F8DF7)),
        AccentSwatch("Indigo", "#6366F1", Color(0xFF6366F1)),
        AccentSwatch("Violet", "#8B5CF6", Color(0xFF8B5CF6)),
        AccentSwatch("Rose", "#E11D48", Color(0xFFE11D48)),
        AccentSwatch("Coral", "#EA580C", Color(0xFFEA580C)),
        AccentSwatch("Amber", "#D97706", Color(0xFFD97706)),
        AccentSwatch("Emerald", "#059669", Color(0xFF059669)),
        AccentSwatch("Teal", "#0D9488", Color(0xFF0D9488)),
        AccentSwatch("Slate", "#64748B", Color(0xFF64748B)),
    )

private const val MAX_NOTES_LEN = 360
