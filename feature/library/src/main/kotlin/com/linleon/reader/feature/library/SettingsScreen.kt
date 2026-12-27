package com.linleon.reader.feature.library

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.ScaffoldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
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
import com.composables.icons.lucide.BookOpen
import com.composables.icons.lucide.ChevronRight
import com.composables.icons.lucide.Clock
import com.composables.icons.lucide.DatabaseBackup
import com.composables.icons.lucide.FolderOpen
import com.composables.icons.lucide.Info
import com.composables.icons.lucide.Languages
import com.composables.icons.lucide.LayoutGrid
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Palette
import com.composables.icons.lucide.Pencil
import com.composables.icons.lucide.SlidersHorizontal
import com.composables.icons.lucide.Sparkles
import com.composables.icons.lucide.ToolCase
import com.composables.icons.lucide.Volume2
import com.linleon.reader.core.ui.components.QuietChoicePill
import com.linleon.reader.core.ui.components.QuietGroupCard
import com.linleon.reader.core.ui.components.QuietHairlineDivider
import com.linleon.reader.core.ui.components.QuietSegmentedRow
import com.linleon.reader.core.ui.components.QuietSoftSwitch
import com.linleon.reader.core.ui.components.QuietSwitchRow
import com.linleon.reader.core.ui.components.QuietThemeSwatchCapsules
import com.linleon.reader.core.ui.components.QuietThinSlider
import com.linleon.reader.core.ui.components.ReaderBackButton
import com.linleon.reader.core.ui.components.ReaderTopBar
import com.linleon.reader.core.ui.components.quietCardRowHighlight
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
 * Quiet Reader Settings page organized into 4 groups:
 * 1. Appearance & Library (Theme studio, App theme, Extra dim + slider, Library & navigation)
 * 2. Reading (Fullscreen, Open last book, Keep screen on, Reader layout, Gestures, TTS, Local AI)
 * 3. Data & Tools (File scan, Backup & restore, Toolbox)
 * 4. General & About (Interface language pills, About & updates)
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
    onOpenDictionarySettings: () -> Unit = {},
    onOpenNotes: () -> Unit = {},
    onOpenReadingStats: () -> Unit = {},
    onOpenThemeStudio: () -> Unit = {},
    onOpenLibrarySettings: () -> Unit = {},
    onOpenBackupRestore: () -> Unit = {},
    onOpenReaderLayoutStudio: () -> Unit = {},
    onOpenGestureStudio: () -> Unit = {},
    onOpenToolbox: () -> Unit = {},
    onOpenAbout: () -> Unit = {},
    onExportBackup: () -> Unit = {},
    onImportBackup: () -> Unit = {},
    cacheSnapshotBytes: Long = 0L,
    cacheConvertedEpubBytes: Long = 0L,
    onClearCache: () -> Unit = {},
    showBackButton: Boolean = true,
) {
    val spacing = LocalReaderSpacing.current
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

    val gridDisplayMode = settings.effectiveLibraryDisplayMode(isList = false)
    val gridFrameMode = settings.effectiveLibraryFrameMode(isList = false)
    val gridViewLabel = stringResource(UiR.string.settings_library_grid)
    val gridDisplayLabel =
        when (gridDisplayMode) {
            LibraryCardDisplayMode.CUSTOM -> stringResource(UiR.string.settings_library_display_custom)
            LibraryCardDisplayMode.TITLE_ONLY -> stringResource(UiR.string.settings_library_display_title_only)
            LibraryCardDisplayMode.COVER_ONLY -> stringResource(UiR.string.settings_library_display_cover_only)
        }
    val gridFrameLabel =
        when (gridFrameMode) {
            LibraryCardFrameMode.AUTO -> stringResource(UiR.string.settings_library_frame_auto)
            LibraryCardFrameMode.FRAMELESS -> stringResource(UiR.string.settings_library_frame_frameless)
            LibraryCardFrameMode.CARD -> stringResource(UiR.string.settings_library_frame_card)
        }
    val libraryNavSummary =
        if (settings.showLibraryBottomBar) {
            stringResource(
                UiR.string.settings_library_and_nav_sub,
                gridViewLabel,
                gridDisplayLabel,
                gridFrameLabel,
                settings.libraryBarItems.size + 1,
            )
        } else {
            stringResource(
                UiR.string.settings_library_and_nav_sub_hidden,
                gridViewLabel,
                gridDisplayLabel,
                gridFrameLabel,
            )
        }

    Scaffold(
        modifier = modifier,
        containerColor = MaterialTheme.colorScheme.background,
        contentWindowInsets = if (showBackButton) ScaffoldDefaults.contentWindowInsets else WindowInsets.statusBars,
        topBar = {
            ReaderTopBar(
                title = stringResource(UiR.string.settings_and_updates),
                onTitleClick = if (showBackButton) onBack else null,
                navigationIcon = {
                    if (showBackButton) {
                        ReaderBackButton(onClick = onBack) {
                            Icon(
                                Lucide.ArrowLeft,
                                contentDescription = stringResource(UiR.string.action_back),
                                tint = chrome.ink,
                            )
                        }
                    }
                },
            )
        },
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding =
                PaddingValues(
                    start = spacing.md,
                    end = spacing.md,
                    top = innerPadding.calculateTopPadding() + spacing.xs,
                    bottom = innerPadding.calculateBottomPadding() + spacing.md,
                ),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            // 1. Appearance & Library
            item(key = "appearance_label") {
                SettingsSectionLabel(stringResource(UiR.string.settings_section_appearance_library), chrome)
            }
            item(key = "appearance_card") {
                QuietGroupCard(chrome = chrome) {
                    Row(
                        modifier =
                            Modifier
                                .fillMaxWidth()
                                .quietCardRowHighlight(
                                    chrome = chrome,
                                    onClick = onOpenThemeStudio,
                                ).padding(vertical = 2.dp),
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
                    val modes = listOf(AppThemeMode.SYSTEM, AppThemeMode.LIGHT, AppThemeMode.DARK)
                    QuietSegmentedRow(
                        title = stringResource(UiR.string.settings_app_theme),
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
                        title = stringResource(UiR.string.theme_tab_oled_black),
                        subtitle = stringResource(UiR.string.theme_tab_oled_black_sub),
                        checked = settings.oledPureBlack,
                        onCheckedChange = { enabled -> onUpdateSettings { it.copy(oledPureBlack = enabled) } },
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
                    QuietSettingsNavRow(
                        icon = Lucide.BookOpen,
                        title = stringResource(UiR.string.settings_library_and_nav),
                        subtitle = libraryNavSummary,
                        chrome = chrome,
                        onClick = onOpenLibrarySettings,
                    )
                }
            }

            // 2. Reading
            item(key = "reading_label") {
                SettingsSectionLabel(stringResource(UiR.string.settings_section_reading), chrome)
            }
            item(key = "reading_card") {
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
                    QuietSwitchRow(
                        title = stringResource(UiR.string.reader_overlay_blur_title),
                        subtitle = stringResource(UiR.string.reader_overlay_blur_sub),
                        checked = settings.readerOverlayBlurEnabled,
                        onCheckedChange = { enabled -> onUpdateSettings { it.copy(readerOverlayBlurEnabled = enabled) } },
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
                    QuietHairlineDivider(chrome)
                    QuietSettingsNavRow(
                        icon = Lucide.Languages,
                        title = stringResource(UiR.string.dict_manage_title),
                        subtitle = stringResource(UiR.string.dict_manage_sub),
                        chrome = chrome,
                        onClick = onOpenDictionarySettings,
                    )
                    QuietHairlineDivider(chrome)
                    QuietSettingsNavRow(
                        icon = Lucide.Pencil,
                        title = stringResource(UiR.string.notes_title),
                        subtitle = stringResource(UiR.string.notes_settings_sub),
                        chrome = chrome,
                        onClick = onOpenNotes,
                    )
                    QuietHairlineDivider(chrome)
                    QuietSettingsNavRow(
                        icon = Lucide.Clock,
                        title = stringResource(UiR.string.stats_title),
                        subtitle = stringResource(UiR.string.settings_stats_sub),
                        chrome = chrome,
                        onClick = onOpenReadingStats,
                    )
                }
            }

            // 3. Data & Tools
            item(key = "data_tools_label") {
                SettingsSectionLabel(stringResource(UiR.string.settings_section_data_tools), chrome)
            }
            item(key = "data_tools_card") {
                QuietGroupCard(chrome = chrome) {
                    QuietSettingsNavRow(
                        icon = Lucide.FolderOpen,
                        title = stringResource(UiR.string.library_file_scan),
                        subtitle = stringResource(UiR.string.settings_file_scan_sub, bookCount, folderCount),
                        chrome = chrome,
                        onClick = onOpenFileScan,
                    )
                    QuietHairlineDivider(chrome)
                    QuietSettingsNavRow(
                        icon = Lucide.DatabaseBackup,
                        title = stringResource(UiR.string.settings_backup_restore),
                        subtitle = stringResource(UiR.string.settings_backup_restore_sub),
                        chrome = chrome,
                        onClick = onOpenBackupRestore,
                    )
                    QuietHairlineDivider(chrome)
                    QuietSettingsNavRow(
                        icon = Lucide.ToolCase,
                        title = stringResource(UiR.string.nav_toolbox),
                        subtitle = stringResource(UiR.string.settings_toolbox_sub),
                        chrome = chrome,
                        onClick = onOpenToolbox,
                    )
                }
            }

            // 3b. Cache & Performance
            item(key = "cache_perf_label") {
                SettingsSectionLabel(stringResource(UiR.string.settings_section_cache_performance), chrome)
            }
            item(key = "cache_perf_card") {
                QuietGroupCard(chrome = chrome) {
                    QuietSwitchRow(
                        title = stringResource(UiR.string.settings_epub_bg_preload_title),
                        subtitle = stringResource(UiR.string.settings_epub_bg_preload_sub),
                        checked = settings.epubBackgroundPreloadEnabled,
                        onCheckedChange = { enabled ->
                            onUpdateSettings { it.copy(epubBackgroundPreloadEnabled = enabled) }
                        },
                        chrome = chrome,
                    )
                    QuietHairlineDivider(chrome)
                    QuietSwitchRow(
                        title = stringResource(UiR.string.settings_epub_snapshot_title),
                        subtitle = stringResource(UiR.string.settings_epub_snapshot_sub),
                        checked = settings.epubLastPageSnapshotEnabled,
                        onCheckedChange = { enabled ->
                            onUpdateSettings { it.copy(epubLastPageSnapshotEnabled = enabled) }
                        },
                        chrome = chrome,
                    )
                    QuietHairlineDivider(chrome)
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
                            Text(
                                text = stringResource(UiR.string.settings_cache_storage_title),
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.Medium,
                                color = chrome.ink,
                            )
                            Text(
                                text =
                                    stringResource(
                                        UiR.string.settings_cache_storage_sub,
                                        formatCacheBytes(cacheSnapshotBytes),
                                        formatCacheBytes(cacheConvertedEpubBytes),
                                    ),
                                style = MaterialTheme.typography.bodySmall,
                                color = chrome.inkMuted,
                            )
                        }
                        QuietChoicePill(
                            label = stringResource(UiR.string.settings_cache_clear_action),
                            selected = false,
                            chrome = chrome,
                            onClick = onClearCache,
                        )
                    }
                }
            }

            // 4. General & About
            item(key = "general_label") {
                SettingsSectionLabel(stringResource(UiR.string.settings_section_general_about), chrome)
            }
            item(key = "general_card") {
                QuietGroupCard(chrome = chrome) {
                    Text(
                        text = stringResource(UiR.string.interface_language),
                        style = MaterialTheme.typography.titleSmall,
                        color = chrome.ink,
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        for ((tag, label) in SUPPORTED_APP_LANGUAGES) {
                            val displayLabel =
                                if (tag.isEmpty()) stringResource(UiR.string.reader_theme_system) else label
                            QuietSettingsPill(
                                label = displayLabel,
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
                    QuietHairlineDivider(chrome)
                    Row(
                        modifier =
                            Modifier
                                .fillMaxWidth()
                                .quietCardRowHighlight(
                                    chrome = chrome,
                                    onClick = onOpenAbout,
                                ).padding(vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        SettingsIconBadge(Lucide.Info, chrome)
                        Column(modifier = Modifier.weight(1f).padding(horizontal = 12.dp)) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Text(
                                    "Reader v${updateState.currentVersion}", // i18n-ignore
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.Medium,
                                    color = chrome.ink,
                                )
                                if (updateState.isDebugBuild) {
                                    DebugBuildBadge()
                                }
                            }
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
            }
            item(key = "privacy_note") {
                Text(
                    text = stringResource(UiR.string.settings_privacy_note),
                    style = MaterialTheme.typography.bodySmall,
                    color = chrome.inkMuted,
                    modifier = Modifier.padding(horizontal = 4.dp),
                )
            }
        }
    }
}

@Composable
internal fun UpdateReminderBadge(chrome: QuietChromeTokens) {
    Row(
        modifier =
            Modifier
                .clip(CircleShape)
                .background(chrome.accentSoft)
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
internal fun DebugBuildBadge() {
    val isDark = LocalReaderIsDark.current
    val badgeTextColor = if (isDark) Color(0xFFFBBF24) else Color(0xFFB45309)
    val badgeBgColor = if (isDark) Color(0x28FBBF24) else Color(0x1FD97706)
    Box(
        modifier =
            Modifier
                .clip(CircleShape)
                .background(badgeBgColor)
                .padding(horizontal = 8.dp, vertical = 2.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = "Debug", // i18n-ignore
            color = badgeTextColor,
            fontSize = 11.sp,
            fontWeight = FontWeight.SemiBold,
            letterSpacing = 0.2.sp,
        )
    }
}

@Composable
internal fun QuietSettingsPill(
    label: String,
    selected: Boolean,
    chrome: QuietChromeTokens,
    onClick: () -> Unit,
) {
    QuietChoicePill(
        label = label,
        selected = selected,
        chrome = chrome,
        onClick = onClick,
    )
}

@Composable
internal fun SettingsIconBadge(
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
internal fun QuietSettingsNavRow(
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
                .quietCardRowHighlight(
                    chrome = chrome,
                    onClick = onClick,
                ).padding(vertical = 2.dp),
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
internal fun SettingsSectionLabel(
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

private fun formatCacheBytes(bytes: Long): String =
    when {
        bytes < 1024L -> "$bytes B"
        bytes < 1024L * 1024L -> "${"%.1f".format(bytes / 1024.0)} KB"
        else -> "${"%.1f".format(bytes / (1024.0 * 1024.0))} MB"
    }
