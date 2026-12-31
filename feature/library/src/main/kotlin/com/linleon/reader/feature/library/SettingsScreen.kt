package com.linleon.reader.feature.library

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.ScaffoldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.composables.icons.lucide.ArrowLeft
import com.composables.icons.lucide.BookOpen
import com.composables.icons.lucide.Check
import com.composables.icons.lucide.ChevronDown
import com.composables.icons.lucide.ChevronRight
import com.composables.icons.lucide.Clock
import com.composables.icons.lucide.Cpu
import com.composables.icons.lucide.DatabaseBackup
import com.composables.icons.lucide.FolderOpen
import com.composables.icons.lucide.HardDrive
import com.composables.icons.lucide.Info
import com.composables.icons.lucide.Languages
import com.composables.icons.lucide.LayoutGrid
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Palette
import com.composables.icons.lucide.Pencil
import com.composables.icons.lucide.SlidersHorizontal
import com.composables.icons.lucide.Sparkles
import com.composables.icons.lucide.ToolCase
import com.composables.icons.lucide.TriangleAlert
import com.composables.icons.lucide.Volume2
import com.linleon.reader.core.ui.components.LocalFloatingBottomBarClearance
import com.linleon.reader.core.ui.components.LocalQuietGlassBackdrop
import com.linleon.reader.core.ui.components.LocalQuietGlassEnabled
import com.linleon.reader.core.ui.components.LocalQuietGlassLiquid
import com.linleon.reader.core.ui.components.LocalQuietGlassRuntimePolicy
import com.linleon.reader.core.ui.components.QuietChoicePill
import com.linleon.reader.core.ui.components.QuietGlassBackdropState
import com.linleon.reader.core.ui.components.QuietGroupCard
import com.linleon.reader.core.ui.components.QuietHairlineDivider
import com.linleon.reader.core.ui.components.QuietPopupMenu
import com.linleon.reader.core.ui.components.QuietPopupMenuItem
import com.linleon.reader.core.ui.components.QuietSegmentedRow
import com.linleon.reader.core.ui.components.QuietSwitchRow
import com.linleon.reader.core.ui.components.ReaderBackButton
import com.linleon.reader.core.ui.components.ReaderTopBar
import com.linleon.reader.core.ui.components.captureQuietGlassBackdrop
import com.linleon.reader.core.ui.components.quietCardRowHighlight
import com.linleon.reader.core.ui.components.rememberQuietGlassBackdropState
import com.linleon.reader.core.ui.components.rememberQuietGlassRuntimePolicy
import com.linleon.reader.core.ui.localizedLabel
import com.linleon.reader.core.ui.theme.LocalReaderIsDark
import com.linleon.reader.core.ui.theme.LocalReaderSpacing
import com.linleon.reader.core.ui.theme.QuietChromeTokens
import com.linleon.reader.core.ui.theme.QuietReaderPalettes
import com.linleon.reader.core.ui.theme.localizedLabel
import com.linleon.reader.model.AppThemeMode
import com.linleon.reader.model.LibraryCardDisplayMode
import com.linleon.reader.model.LocalAiAvailability
import com.linleon.reader.model.LocalAiBackend
import com.linleon.reader.model.ReaderSettings
import com.linleon.reader.model.TtsPlayerGlassStyle
import com.linleon.reader.core.ui.R as UiR

private const val LANG_FADE_DURATION_MS = 180
private const val LANG_EDGE_FADE_DP = 28
private const val LANG_EDGE_FADE_MAX_RATIO = 0.25f
private const val LANG_EDGE_FADE_EPSILON = 0.01f
private const val KEEP_SCREEN_ON_5M = 5
private const val KEEP_SCREEN_ON_10M = 10
private const val KEEP_SCREEN_ON_15M = 15
private const val KEEP_SCREEN_ON_30M = 30
private const val KEEP_SCREEN_ON_60M = 60

/**
 * Quiet Reader Settings hub (strict 2-layer architecture):
 * - Top quick-access icon row (Notes, Stats, Toolbox, Scan)
 * - 1. Appearance (App Theme, OLED Black, Theme & Display, Glass & Overlays, Library & Navigation)
 * - 2. Reading (Fullscreen, Open last book, Keep screen on dropdown, Reader Layout, Gestures)
 * - 3. Tools & AI (TTS, Dictionaries, Local AI)
 * - 4. Data & General (Backup & Restore, Storage & Cache, Interface Language with edge fade, About)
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
    onOpenGlassSettings: () -> Unit = {},
    onOpenBackupRestore: () -> Unit = {},
    onOpenReaderDefaults: () -> Unit = {},
    onOpenReaderLayoutStudio: () -> Unit = {},
    onOpenGestureStudio: () -> Unit = {},
    onOpenToolbox: () -> Unit = {},
    onOpenStorageCache: () -> Unit = {},
    onOpenAbout: () -> Unit = {},
    onOpenDeveloperOptions: () -> Unit = {},
    onExportBackup: () -> Unit = {},
    onImportBackup: () -> Unit = {},
    cacheSnapshotBytes: Long = 0L,
    cacheConvertedEpubBytes: Long = 0L,
    onClearCache: () -> Unit = {},
    localAiAvailability: LocalAiAvailability? = null,
    showBackButton: Boolean = true,
) {
    val spacing = LocalReaderSpacing.current
    val chrome =
        QuietReaderPalettes.deriveChrome(
            bg = MaterialTheme.colorScheme.background,
            ink = MaterialTheme.colorScheme.onBackground,
            accent = MaterialTheme.colorScheme.primary,
        )

    val gridDisplayLabel =
        when (settings.effectiveLibraryDisplayMode(isList = false)) {
            LibraryCardDisplayMode.CUSTOM -> stringResource(UiR.string.settings_library_display_custom)
            LibraryCardDisplayMode.TITLE_ONLY -> stringResource(UiR.string.settings_library_display_title_only)
            LibraryCardDisplayMode.COVER_ONLY -> stringResource(UiR.string.settings_library_display_cover_only)
        }
    val glassStyleLabel =
        when (settings.effectiveReaderOverlayGlassStyle) {
            TtsPlayerGlassStyle.AUTO, TtsPlayerGlassStyle.FROSTED -> stringResource(UiR.string.tts_player_style_frosted_short)
            TtsPlayerGlassStyle.SOLID -> stringResource(UiR.string.tts_player_style_solid_short)
            TtsPlayerGlassStyle.LIQUID_GLASS -> stringResource(UiR.string.tts_player_style_liquid_short)
        }

    val glassEnabled = LocalQuietGlassEnabled.current
    val liquidGlass = LocalQuietGlassLiquid.current
    val glassPolicy = LocalQuietGlassRuntimePolicy.current ?: rememberQuietGlassRuntimePolicy()
    val useLiveGlassPopups = glassEnabled && liquidGlass && glassPolicy.allowLiveRefraction
    val settingsGlassBackdrop = rememberQuietGlassBackdropState()
    var keepScreenOnMenuExpanded by remember { mutableStateOf(false) }

    Box(
        modifier =
            modifier
                .fillMaxSize()
                .captureQuietGlassBackdrop(
                    state = settingsGlassBackdrop,
                    enabled = useLiveGlassPopups && keepScreenOnMenuExpanded,
                    captureVitro = true,
                    captureFrosted = false,
                ).background(MaterialTheme.colorScheme.background),
    ) {
        Scaffold(
            modifier = Modifier.fillMaxSize(),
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
            val floatingBarClearance = LocalFloatingBottomBarClearance.current
            Column(
                modifier =
                    Modifier
                        .fillMaxSize()
                        .padding(innerPadding)
                        .verticalScroll(rememberScrollState())
                        .padding(
                            start = spacing.md,
                            end = spacing.md,
                            top = spacing.xs,
                            bottom = spacing.md + floatingBarClearance,
                        ),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                // Top quick-access destinations shared with the navigation bar
                SettingsQuickAccessCard(
                    chrome = chrome,
                    onOpenNotes = onOpenNotes,
                    onOpenReadingStats = onOpenReadingStats,
                    onOpenToolbox = onOpenToolbox,
                    onOpenFileScan = onOpenFileScan,
                )

                // 1. Appearance
                SettingsSectionLabel(stringResource(UiR.string.settings_section_appearance), chrome)
                QuietGroupCard(chrome = chrome) {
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
                    QuietSettingsNavRow(
                        icon = Lucide.Palette,
                        title = stringResource(UiR.string.settings_theme_customization),
                        subtitle = null,
                        trailingValue = settings.backgroundTexture.localizedLabel(),
                        chrome = chrome,
                        onClick = onOpenThemeStudio,
                    )
                    QuietHairlineDivider(chrome)
                    QuietSettingsNavRow(
                        icon = Lucide.Sparkles,
                        title = stringResource(UiR.string.settings_glass_overlays),
                        subtitle = null,
                        trailingValue = glassStyleLabel,
                        chrome = chrome,
                        onClick = onOpenGlassSettings,
                    )
                    QuietHairlineDivider(chrome)
                    QuietSettingsNavRow(
                        icon = Lucide.BookOpen,
                        title = stringResource(UiR.string.settings_library_and_nav),
                        subtitle = null,
                        trailingValue = gridDisplayLabel,
                        chrome = chrome,
                        onClick = onOpenLibrarySettings,
                    )
                }

                // 2. Reading
                SettingsSectionLabel(stringResource(UiR.string.settings_section_reading), chrome)
                QuietGroupCard(chrome = chrome) {
                    QuietSwitchRow(
                        title = stringResource(UiR.string.settings_fullscreen),
                        subtitle = stringResource(UiR.string.settings_fullscreen_sub),
                        checked = settings.fullScreenMode,
                        onCheckedChange = { enabled ->
                            onUpdateSettings {
                                it.copy(
                                    fullScreenMode = enabled,
                                    hideReaderStatusBar = enabled,
                                    hideReaderNavigationBar = enabled,
                                )
                            }
                        },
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
                    KeepScreenOnDropdownRow(
                        settings = settings,
                        chrome = chrome,
                        expanded = keepScreenOnMenuExpanded,
                        onExpandedChange = { keepScreenOnMenuExpanded = it },
                        popupBackdrop = if (useLiveGlassPopups) settingsGlassBackdrop else null,
                        onSelectMinutes = { minutes ->
                            onUpdateSettings {
                                it.copy(
                                    keepScreenOnMinutes = minutes,
                                    keepScreenOnWhileReading = false,
                                )
                            }
                        },
                    )
                    QuietHairlineDivider(chrome)
                    QuietSettingsNavRow(
                        icon = Lucide.BookOpen,
                        title = stringResource(UiR.string.settings_reader_defaults),
                        subtitle = null,
                        trailingValue = "${(settings.fontSizeScale * 16f).toInt()}sp · ${settings.fontFamily}",
                        chrome = chrome,
                        onClick = onOpenReaderDefaults,
                    )
                    QuietHairlineDivider(chrome)
                    QuietSettingsNavRow(
                        icon = Lucide.LayoutGrid,
                        title = stringResource(UiR.string.settings_reader_layout),
                        subtitle = null,
                        chrome = chrome,
                        onClick = onOpenReaderLayoutStudio,
                    )
                    QuietHairlineDivider(chrome)
                    QuietSettingsNavRow(
                        icon = Lucide.SlidersHorizontal,
                        title = stringResource(UiR.string.settings_gestures),
                        subtitle = null,
                        trailingValue = settings.gestureConfig.preset.localizedLabel(),
                        chrome = chrome,
                        onClick = onOpenGestureStudio,
                    )
                }

                // 3. Tools & AI
                SettingsSectionLabel(stringResource(UiR.string.settings_section_tools_ai), chrome)
                QuietGroupCard(chrome = chrome) {
                    QuietSettingsNavRow(
                        icon = Lucide.Volume2,
                        title = stringResource(UiR.string.settings_tts),
                        subtitle = null,
                        trailingValue = "${"%.2f".format(settings.ttsSpeechRate)}×",
                        chrome = chrome,
                        onClick = onOpenTtsSettings,
                    )
                    QuietHairlineDivider(chrome)
                    QuietSettingsNavRow(
                        icon = Lucide.Languages,
                        title = stringResource(UiR.string.dict_manage_title),
                        subtitle = null,
                        chrome = chrome,
                        onClick = onOpenDictionarySettings,
                    )
                    QuietHairlineDivider(chrome)
                    val showLocalAiWarning =
                        settings.localAiBackend != LocalAiBackend.OFF &&
                            localAiAvailability != null &&
                            !localAiAvailability.isChecking &&
                            !localAiAvailability.isAvailable
                    val localAiTrailing =
                        if (showLocalAiWarning) {
                            "${settings.localAiBackend.localizedLabel()} · ${stringResource(UiR.string.settings_local_ai_not_ready)}"
                        } else {
                            settings.localAiBackend.localizedLabel()
                        }
                    QuietSettingsNavRow(
                        icon = Lucide.Cpu,
                        title = stringResource(UiR.string.settings_local_ai),
                        subtitle = null,
                        trailingValue = localAiTrailing,
                        trailingWarning = showLocalAiWarning,
                        chrome = chrome,
                        onClick = onOpenLocalAiSettings,
                    )
                }

                // 4. Data & General
                SettingsSectionLabel(stringResource(UiR.string.settings_section_data_general), chrome)
                QuietGroupCard(chrome = chrome) {
                    QuietSettingsNavRow(
                        icon = Lucide.DatabaseBackup,
                        title = stringResource(UiR.string.settings_backup_restore),
                        subtitle = null,
                        chrome = chrome,
                        onClick = onOpenBackupRestore,
                    )
                    QuietHairlineDivider(chrome)
                    QuietSettingsNavRow(
                        icon = Lucide.HardDrive,
                        title = stringResource(UiR.string.settings_storage_cache),
                        subtitle = null,
                        trailingValue = formatCacheBytes(cacheSnapshotBytes + cacheConvertedEpubBytes),
                        chrome = chrome,
                        onClick = onOpenStorageCache,
                    )
                    QuietHairlineDivider(chrome)
                    InterfaceLanguageCardRow(
                        selectedLanguageTag = selectedLanguageTag,
                        chrome = chrome,
                        onSelectLanguage = onSelectLanguage,
                    )
                    QuietHairlineDivider(chrome)
                    SettingsAboutRow(
                        updateState = updateState,
                        chrome = chrome,
                        onOpenAbout = onOpenAbout,
                    )
                    if (settings.developerOptionsEnabled) {
                        QuietHairlineDivider(chrome)
                        QuietSettingsNavRow(
                            icon = Lucide.SlidersHorizontal,
                            title = stringResource(UiR.string.about_developer_options),
                            subtitle = null,
                            chrome = chrome,
                            onClick = onOpenDeveloperOptions,
                        )
                    }
                }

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
private fun SettingsQuickAccessCard(
    chrome: QuietChromeTokens,
    onOpenNotes: () -> Unit,
    onOpenReadingStats: () -> Unit,
    onOpenToolbox: () -> Unit,
    onOpenFileScan: () -> Unit,
) {
    QuietGroupCard(
        chrome = chrome,
        horizontalPadding = 0.dp,
        verticalPadding = 0.dp,
        itemSpacing = 0.dp,
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            QuickAccessTile(
                icon = Lucide.Pencil,
                label = stringResource(UiR.string.notes_title),
                chrome = chrome,
                onClick = onOpenNotes,
                modifier = Modifier.weight(1f),
            )
            QuickAccessVerticalDivider(chrome)
            QuickAccessTile(
                icon = Lucide.Clock,
                label = stringResource(UiR.string.nav_stats),
                chrome = chrome,
                onClick = onOpenReadingStats,
                modifier = Modifier.weight(1f),
            )
            QuickAccessVerticalDivider(chrome)
            QuickAccessTile(
                icon = Lucide.ToolCase,
                label = stringResource(UiR.string.nav_toolbox),
                chrome = chrome,
                onClick = onOpenToolbox,
                modifier = Modifier.weight(1f),
            )
            QuickAccessVerticalDivider(chrome)
            QuickAccessTile(
                icon = Lucide.FolderOpen,
                label = stringResource(UiR.string.nav_sources),
                chrome = chrome,
                onClick = onOpenFileScan,
                modifier = Modifier.weight(1f),
            )
        }
    }
}

@Composable
private fun QuickAccessVerticalDivider(chrome: QuietChromeTokens) {
    Box(
        modifier =
            Modifier
                .width(1.dp)
                .height(28.dp)
                .background(chrome.border),
    )
}

@Composable
private fun QuickAccessTile(
    icon: ImageVector,
    label: String,
    chrome: QuietChromeTokens,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier =
            modifier
                .clickable(onClick = onClick)
                .padding(vertical = 16.dp, horizontal = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        Icon(
            imageVector = icon,
            contentDescription = label,
            modifier = Modifier.size(20.dp),
            tint = chrome.accent,
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.Medium,
            color = chrome.ink,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun KeepScreenOnDropdownRow(
    settings: ReaderSettings,
    chrome: QuietChromeTokens,
    expanded: Boolean,
    onExpandedChange: (Boolean) -> Unit,
    popupBackdrop: QuietGlassBackdropState? = null,
    onSelectMinutes: (Int) -> Unit,
) {
    val activeMinutes = settings.sanitizedKeepScreenOnMinutes
    val offLabel = stringResource(UiR.string.settings_keep_screen_on_off)
    val fiveMinLabel = stringResource(UiR.string.settings_keep_screen_on_5m)
    val tenMinLabel = stringResource(UiR.string.settings_keep_screen_on_10m)
    val fifteenMinLabel = stringResource(UiR.string.settings_keep_screen_on_15m)
    val thirtyMinLabel = stringResource(UiR.string.settings_keep_screen_on_30m)
    val sixtyMinLabel = stringResource(UiR.string.settings_keep_screen_on_60m)
    val alwaysLabel = stringResource(UiR.string.settings_keep_screen_on_always)

    val currentValueLabel =
        when {
            activeMinutes == KEEP_SCREEN_ON_5M -> fiveMinLabel
            activeMinutes == KEEP_SCREEN_ON_10M -> tenMinLabel
            activeMinutes == KEEP_SCREEN_ON_15M -> fifteenMinLabel
            activeMinutes == KEEP_SCREEN_ON_30M -> thirtyMinLabel
            activeMinutes == KEEP_SCREEN_ON_60M -> sixtyMinLabel
            settings.keepScreenOnWhileReading -> alwaysLabel
            else -> offLabel
        }

    val options =
        listOf(
            0 to offLabel,
            KEEP_SCREEN_ON_5M to fiveMinLabel,
            KEEP_SCREEN_ON_10M to tenMinLabel,
            KEEP_SCREEN_ON_15M to fifteenMinLabel,
            KEEP_SCREEN_ON_30M to thirtyMinLabel,
            KEEP_SCREEN_ON_60M to sixtyMinLabel,
        )

    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .quietCardRowHighlight(
                    chrome = chrome,
                    onClick = { onExpandedChange(true) },
                ).padding(vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
            Text(
                text = stringResource(UiR.string.settings_keep_screen_on),
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium,
                color = chrome.ink,
            )
            Text(
                text = stringResource(UiR.string.settings_keep_screen_on_sub),
                style = MaterialTheme.typography.bodySmall,
                color = chrome.inkMuted,
            )
        }
        Box {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(
                    text = currentValueLabel,
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Medium,
                    color = chrome.accent,
                    maxLines = 1,
                )
                Icon(
                    imageVector = Lucide.ChevronDown,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp),
                    tint = chrome.inkMuted,
                )
            }
            CompositionLocalProvider(LocalQuietGlassBackdrop provides popupBackdrop) {
                QuietPopupMenu(
                    expanded = expanded,
                    onDismissRequest = { onExpandedChange(false) },
                    chrome = chrome,
                    minWidth = 148.dp,
                    maxWidth = 192.dp,
                ) {
                    for ((minutes, label) in options) {
                        val isSelected = activeMinutes == minutes && !(minutes == 0 && settings.keepScreenOnWhileReading)
                        QuietPopupMenuItem(
                            text = label,
                            leadingIcon = {
                                if (isSelected) {
                                    Icon(
                                        imageVector = Lucide.Check,
                                        contentDescription = null,
                                        modifier = Modifier.size(16.dp),
                                        tint = chrome.accent,
                                    )
                                } else {
                                    Spacer(Modifier.size(16.dp))
                                }
                            },
                            chrome = chrome,
                            onClick = {
                                onExpandedChange(false)
                                onSelectMinutes(minutes)
                            },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun InterfaceLanguageCardRow(
    selectedLanguageTag: String,
    chrome: QuietChromeTokens,
    onSelectLanguage: (String) -> Unit,
) {
    val langScrollState = rememberScrollState()
    val canScrollLeft by remember { derivedStateOf { langScrollState.canScrollBackward } }
    val canScrollRight by remember { derivedStateOf { langScrollState.canScrollForward } }
    val leftFadeAlpha by animateFloatAsState(
        targetValue = if (canScrollLeft) 1f else 0f,
        animationSpec = tween(durationMillis = LANG_FADE_DURATION_MS),
        label = "lang_left_fade",
    )
    val rightFadeAlpha by animateFloatAsState(
        targetValue = if (canScrollRight) 1f else 0f,
        animationSpec = tween(durationMillis = LANG_FADE_DURATION_MS),
        label = "lang_right_fade",
    )

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            text = stringResource(UiR.string.interface_language),
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.Medium,
            color = chrome.ink,
        )
        Box(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .graphicsLayer(compositingStrategy = CompositingStrategy.Offscreen)
                    .drawWithContent {
                        drawContent()
                        val fadePx = LANG_EDGE_FADE_DP.dp.toPx().coerceAtMost(size.width * LANG_EDGE_FADE_MAX_RATIO)
                        if (fadePx > 0f && leftFadeAlpha > LANG_EDGE_FADE_EPSILON) {
                            drawRect(
                                brush =
                                    Brush.horizontalGradient(
                                        colors = listOf(Color.Black.copy(alpha = 1f - leftFadeAlpha), Color.Black),
                                        startX = 0f,
                                        endX = fadePx,
                                    ),
                                topLeft = Offset.Zero,
                                size = Size(fadePx, size.height),
                                blendMode = BlendMode.DstIn,
                            )
                        }
                        if (fadePx > 0f && rightFadeAlpha > LANG_EDGE_FADE_EPSILON) {
                            val startX = size.width - fadePx
                            drawRect(
                                brush =
                                    Brush.horizontalGradient(
                                        colors = listOf(Color.Black, Color.Black.copy(alpha = 1f - rightFadeAlpha)),
                                        startX = startX,
                                        endX = size.width,
                                    ),
                                topLeft = Offset(startX, 0f),
                                size = Size(fadePx, size.height),
                                blendMode = BlendMode.DstIn,
                            )
                        }
                    },
        ) {
            Row(
                modifier = Modifier.fillMaxWidth().horizontalScroll(langScrollState),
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
        }
        Text(
            text = stringResource(UiR.string.settings_language_note),
            style = MaterialTheme.typography.bodySmall,
            color = chrome.inkMuted,
        )
    }
}

@Composable
private fun SettingsAboutRow(
    updateState: UpdateCheckUiState,
    chrome: QuietChromeTokens,
    onOpenAbout: () -> Unit,
) {
    val hasUpdate = updateState.availableUpdate != null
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
    subtitle: String? = null,
    chrome: QuietChromeTokens,
    onClick: () -> Unit,
    trailingValue: String? = null,
    trailingWarning: Boolean = false,
) {
    val warningColor = if (LocalReaderIsDark.current) Color(0xFFFBBF24) else Color(0xFFB45309)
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
            Text(
                text = title,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium,
                color = chrome.ink,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (!subtitle.isNullOrBlank()) {
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = chrome.inkMuted,
                )
            }
        }
        if (trailingWarning) {
            Icon(
                imageVector = Lucide.TriangleAlert,
                contentDescription = null,
                modifier = Modifier.size(15.dp),
                tint = warningColor,
            )
            Spacer(Modifier.width(5.dp))
        }
        if (!trailingValue.isNullOrBlank()) {
            Text(
                text = trailingValue,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = if (trailingWarning) FontWeight.Medium else FontWeight.Normal,
                color = if (trailingWarning) warningColor else chrome.inkMuted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(end = 6.dp),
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

internal fun formatCacheBytes(bytes: Long): String =
    when {
        bytes < 1024L -> "$bytes B"
        bytes < 1024L * 1024L -> "${"%.1f".format(bytes / 1024.0)} KB"
        else -> "${"%.1f".format(bytes / (1024.0 * 1024.0))} MB"
    }
