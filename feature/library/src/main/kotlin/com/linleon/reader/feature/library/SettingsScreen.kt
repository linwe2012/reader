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
import com.composables.icons.lucide.ToolCase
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
import com.linleon.reader.core.ui.localizedLabel
import com.linleon.reader.core.ui.theme.LocalReaderIsDark
import com.linleon.reader.core.ui.theme.LocalReaderSpacing
import com.linleon.reader.core.ui.theme.QuietChromeTokens
import com.linleon.reader.core.ui.theme.QuietReaderPalettes
import com.linleon.reader.core.ui.theme.ReaderThemeResolver
import com.linleon.reader.core.ui.theme.localizedLabel
import com.linleon.reader.model.AppThemeMode
import com.linleon.reader.model.LibraryCardDisplayMode
import com.linleon.reader.model.LibraryCardFrameMode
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
    onOpenToolbox: () -> Unit = {},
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
                            Icon(Lucide.ArrowLeft, contentDescription = stringResource(UiR.string.action_back), tint = chrome.ink)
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
            SettingsSectionLabel(stringResource(UiR.string.settings_section_appearance), chrome)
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
                            text = stringResource(UiR.string.settings_theme_customization),
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.Medium,
                            color = chrome.ink,
                        )
                        Text(
                            text = "${resolvedPaper.backgroundHex} · ${settings.backgroundTexture.localizedLabel()}",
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
                Text(
                    stringResource(UiR.string.settings_app_theme),
                    style = MaterialTheme.typography.titleSmall,
                    color = chrome.ink,
                )
                val modes = listOf(AppThemeMode.SYSTEM, AppThemeMode.LIGHT, AppThemeMode.DARK)
                QuietSegmentedControl(
                    items =
                        listOf(
                            stringResource(UiR.string.reader_theme_system),
                            stringResource(UiR.string.reader_theme_light),
                            stringResource(UiR.string.settings_dark),
                        ),
                    selectedIndex = modes.indexOf(settings.appThemeMode).coerceAtLeast(0),
                    onSelect = { idx -> onUpdateSettings { it.copy(appThemeMode = modes[idx]) } },
                    chrome = chrome,
                )
                QuietHairlineDivider(chrome)
                QuietSwitchRow(
                    title = stringResource(UiR.string.settings_extra_dim),
                    subtitle = stringResource(UiR.string.settings_extra_dim_sub),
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
                            text = stringResource(UiR.string.settings_dim_strength),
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
                    title = stringResource(UiR.string.settings_front_bottom_bar),
                    subtitle = stringResource(UiR.string.settings_front_bottom_bar_sub),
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
                                "collections" to stringResource(UiR.string.nav_collections),
                                "sources" to stringResource(UiR.string.nav_sources),
                                "toolbox" to stringResource(UiR.string.nav_toolbox),
                                "settings" to stringResource(UiR.string.nav_settings),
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

            SettingsSectionLabel(stringResource(UiR.string.settings_section_reading), chrome)
            QuietGroupCard(chrome = chrome) {
                QuietSwitchRow(
                    title = stringResource(UiR.string.settings_fullscreen),
                    subtitle = stringResource(UiR.string.settings_fullscreen_sub),
                    checked = settings.fullScreenMode,
                    onCheckedChange = { enabled -> onUpdateSettings { it.copy(fullScreenMode = enabled) } },
                    chrome = chrome,
                )
                QuietHairlineDivider(chrome)
                QuietSwitchRow(
                    title = stringResource(UiR.string.settings_open_last_book),
                    subtitle = stringResource(UiR.string.settings_open_last_book_sub),
                    checked = settings.openLastBookOnLaunch,
                    onCheckedChange = { enabled -> onUpdateSettings { it.copy(openLastBookOnLaunch = enabled) } },
                    chrome = chrome,
                )
                QuietHairlineDivider(chrome)
                QuietSwitchRow(
                    title = stringResource(UiR.string.keep_screen_on_10m),
                    subtitle = stringResource(UiR.string.settings_keep_screen_on_sub),
                    checked = settings.keepScreenOnWhileReading,
                    onCheckedChange = { enabled -> onUpdateSettings { it.copy(keepScreenOnWhileReading = enabled) } },
                    chrome = chrome,
                )
                QuietHairlineDivider(chrome)
                QuietSettingsNavRow(
                    icon = Lucide.LayoutGrid,
                    title = stringResource(UiR.string.settings_reader_layout),
                    subtitle =
                        if (settings.showReaderBottomTabBar) {
                            stringResource(
                                UiR.string.settings_reader_layout_sub,
                                settings.readerTopBarItems.size,
                                settings.readerBottomBarItems.size,
                            )
                        } else {
                            stringResource(UiR.string.settings_reader_layout_hidden_sub)
                        },
                    chrome = chrome,
                    onClick = onOpenReaderLayoutStudio,
                )
                QuietHairlineDivider(chrome)
                QuietSettingsNavRow(
                    icon = Lucide.SlidersHorizontal,
                    title = stringResource(UiR.string.settings_gestures),
                    subtitle =
                        stringResource(
                            UiR.string.settings_gestures_sub,
                            settings.gestureConfig.preset.localizedLabel(),
                            settings.gestureConfig.leftEdgeDrag.localizedLabel(),
                        ),
                    chrome = chrome,
                    onClick = onOpenGestureStudio,
                )
                QuietHairlineDivider(chrome)
                QuietSettingsNavRow(
                    icon = Lucide.Volume2,
                    title = stringResource(UiR.string.settings_tts),
                    subtitle =
                        stringResource(
                            UiR.string.settings_tts_sub,
                            "%.2f".format(settings.ttsSpeechRate),
                            if (settings.ttsMultilingualMode) {
                                stringResource(UiR.string.settings_tts_multilingual)
                            } else {
                                stringResource(UiR.string.settings_tts_single_lang)
                            },
                        ),
                    chrome = chrome,
                    onClick = onOpenTtsSettings,
                )
                QuietHairlineDivider(chrome)
                QuietSettingsNavRow(
                    icon = Lucide.Sparkles,
                    title = stringResource(UiR.string.settings_local_ai),
                    subtitle = stringResource(UiR.string.settings_local_ai_sub, settings.localAiBackend.localizedLabel()),
                    chrome = chrome,
                    onClick = onOpenLocalAiSettings,
                )
            }

            SettingsSectionLabel(stringResource(UiR.string.nav_library), chrome)
            QuietGroupCard(chrome = chrome) {
                var editingList by remember { mutableStateOf(false) }
                val activeDisplayMode = settings.effectiveLibraryDisplayMode(isList = editingList)
                val activeItems = settings.effectiveLibraryItems(isList = editingList)
                val activeFrameMode = settings.effectiveLibraryFrameMode(isList = editingList)

                QuietSegmentedControl(
                    items = listOf(stringResource(UiR.string.settings_library_grid), stringResource(UiR.string.settings_library_list)),
                    selectedIndex = if (editingList) 1 else 0,
                    onSelect = { idx -> editingList = idx == 1 },
                    chrome = chrome,
                )
                if (editingList && settings.libraryListDisplayMode == null && settings.libraryListItems == null) {
                    Text(
                        text = stringResource(UiR.string.settings_library_list_matching_grid),
                        style = MaterialTheme.typography.bodySmall,
                        color = chrome.inkMuted,
                    )
                }
                QuietHairlineDivider(chrome)
                Text(
                    text = stringResource(UiR.string.settings_library_display),
                    style = MaterialTheme.typography.titleSmall,
                    color = chrome.ink,
                )
                val displayModes =
                    listOf(
                        LibraryCardDisplayMode.CUSTOM,
                        LibraryCardDisplayMode.TITLE_ONLY,
                        LibraryCardDisplayMode.COVER_ONLY,
                    )
                QuietSegmentedControl(
                    items =
                        listOf(
                            stringResource(UiR.string.settings_library_display_custom),
                            stringResource(UiR.string.settings_library_display_title_only),
                            stringResource(UiR.string.settings_library_display_cover_only),
                        ),
                    selectedIndex = displayModes.indexOf(activeDisplayMode).coerceAtLeast(0),
                    onSelect = { idx ->
                        val nextMode = displayModes[idx]
                        onUpdateSettings { current ->
                            if (editingList) {
                                current.copy(libraryListDisplayMode = nextMode)
                            } else {
                                current.copy(
                                    libraryCardDisplayMode = nextMode,
                                    libraryTitleOnly = nextMode == LibraryCardDisplayMode.TITLE_ONLY,
                                )
                            }
                        }
                    },
                    chrome = chrome,
                )
                if (activeDisplayMode == LibraryCardDisplayMode.CUSTOM) {
                    QuietHairlineDivider(chrome)
                    Text(
                        text = stringResource(UiR.string.settings_library_show_on_cards),
                        style = MaterialTheme.typography.titleSmall,
                        color = chrome.ink,
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        val cardOptions =
                            listOf(
                                "title" to stringResource(UiR.string.settings_library_item_title),
                                "author" to stringResource(UiR.string.settings_library_item_author),
                                "format" to stringResource(UiR.string.settings_library_item_format),
                                "status" to stringResource(UiR.string.settings_library_item_status),
                                "progress" to stringResource(UiR.string.settings_library_item_progress),
                                "read_time" to stringResource(UiR.string.settings_library_item_read_time),
                            )
                        for ((key, label) in cardOptions) {
                            val selected = key in activeItems
                            QuietSettingsPill(
                                label = label,
                                selected = selected,
                                chrome = chrome,
                                onClick = {
                                    onUpdateSettings { current ->
                                        val base = current.effectiveLibraryItems(isList = editingList)
                                        val next = if (key in base) base - key else base + key
                                        if (editingList) {
                                            current.copy(libraryListItems = next)
                                        } else {
                                            current.copy(
                                                libraryCardItems = next,
                                                showLibraryReadProgress = "progress" in next,
                                            )
                                        }
                                    }
                                },
                            )
                        }
                    }
                }
                QuietHairlineDivider(chrome)
                Text(
                    text = stringResource(UiR.string.settings_library_card_frame),
                    style = MaterialTheme.typography.titleSmall,
                    color = chrome.ink,
                )
                val frameModes = listOf(LibraryCardFrameMode.AUTO, LibraryCardFrameMode.FRAMELESS, LibraryCardFrameMode.CARD)
                QuietSegmentedControl(
                    items =
                        listOf(
                            stringResource(UiR.string.settings_library_frame_auto),
                            stringResource(UiR.string.settings_library_frame_frameless),
                            stringResource(UiR.string.settings_library_frame_card),
                        ),
                    selectedIndex = frameModes.indexOf(activeFrameMode).coerceAtLeast(0),
                    onSelect = { idx ->
                        val nextFrame = frameModes[idx]
                        onUpdateSettings { current ->
                            if (editingList) {
                                current.copy(libraryListFrameMode = nextFrame)
                            } else {
                                current.copy(libraryCardFrameMode = nextFrame)
                            }
                        }
                    },
                    chrome = chrome,
                )
            }

            SettingsSectionLabel(stringResource(UiR.string.settings_section_backup), chrome)
            QuietGroupCard(chrome = chrome) {
                QuietSettingsNavRow(
                    icon = Lucide.ToolCase,
                    title = stringResource(UiR.string.nav_toolbox),
                    subtitle = stringResource(UiR.string.settings_toolbox_sub),
                    chrome = chrome,
                    onClick = onOpenToolbox,
                )
                QuietHairlineDivider(chrome)
                QuietSettingsNavRow(
                    icon = Lucide.FolderOpen,
                    title = stringResource(UiR.string.library_file_scan),
                    subtitle = stringResource(UiR.string.settings_file_scan_sub, bookCount, folderCount),
                    chrome = chrome,
                    onClick = onOpenFileScan,
                )
                QuietHairlineDivider(chrome)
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

            SettingsSectionLabel(stringResource(UiR.string.interface_language), chrome)
            QuietGroupCard(chrome = chrome) {
                Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    for ((tag, label) in SUPPORTED_APP_LANGUAGES) {
                        QuietSettingsPill(
                            label = if (tag.isEmpty()) stringResource(UiR.string.reader_theme_system) else label,
                            selected = selectedLanguageTag == tag,
                            chrome = chrome,
                            onClick = { onSelectLanguage(tag) },
                        )
                    }
                }
                Text(
                    text = stringResource(UiR.string.settings_language_note),
                    style = MaterialTheme.typography.bodySmall,
                    color = chrome.inkMuted,
                )
            }

            SettingsSectionLabel(stringResource(UiR.string.settings_section_about), chrome)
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
                                    stringResource(
                                        UiR.string.settings_update_available,
                                        updateState.availableUpdate.version,
                                    )
                                } else {
                                    stringResource(UiR.string.settings_version_info)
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
                text = stringResource(UiR.string.settings_privacy_note),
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
            text = stringResource(UiR.string.settings_badge_new),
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
                Text(stringResource(UiR.string.about_reader_title), color = chrome.ink)
                if (update != null) {
                    UpdateReminderBadge(chrome = chrome)
                }
            }
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = stringResource(UiR.string.about_installed_version, updateState.currentVersion),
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
                        Text(
                            stringResource(UiR.string.about_auto_check),
                            style = MaterialTheme.typography.bodyMedium,
                            color = chrome.ink,
                        )
                        Text(
                            text = stringResource(UiR.string.about_auto_check_sub),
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
                        color = chrome.inkMuted,
                    )
                }
                if (update != null) {
                    HorizontalDivider(color = chrome.borderSubtle)
                    Text(
                        text = stringResource(UiR.string.about_new_version, update.title, update.version),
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
                            Text(stringResource(UiR.string.about_install_latest_update, update.version))
                        }
                    }
                    if (update.htmlUrl.isNotBlank()) {
                        TextButton(
                            onClick = { onOpenUpdateUrl(update.htmlUrl) },
                            modifier = Modifier.align(Alignment.End),
                        ) {
                            Text(stringResource(UiR.string.about_release_page))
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
