package com.linleon.reader.feature.library

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.composables.icons.lucide.ArrowLeft
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Sparkles
import com.composables.icons.lucide.Volume2
import com.linleon.reader.core.ui.components.QuietGroupCard
import com.linleon.reader.core.ui.components.QuietHairlineDivider
import com.linleon.reader.core.ui.components.QuietSegmentedRow
import com.linleon.reader.core.ui.components.QuietSwitchRow
import com.linleon.reader.core.ui.components.QuietThinSlider
import com.linleon.reader.core.ui.components.ReaderBackButton
import com.linleon.reader.core.ui.components.ReaderTopBar
import com.linleon.reader.core.ui.theme.LocalReaderSpacing
import com.linleon.reader.core.ui.theme.QuietReaderPalettes
import com.linleon.reader.model.BookOpenShaderMode
import com.linleon.reader.model.ReaderSettings
import com.linleon.reader.model.TtsPlayerGlassStyle
import kotlin.math.roundToInt
import com.linleon.reader.core.ui.R as UiR

private const val PBR_THRESHOLD_STEP_MS = 50f

@Composable
fun DeveloperOptionsScreen(
    settings: ReaderSettings,
    onBack: () -> Unit,
    onUpdateSettings: ((ReaderSettings) -> ReaderSettings) -> Unit,
    onOpenGlassSettings: () -> Unit,
    onOpenTtsSettings: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val spacing = LocalReaderSpacing.current
    val chrome =
        QuietReaderPalettes.deriveChrome(
            bg = MaterialTheme.colorScheme.background,
            ink = MaterialTheme.colorScheme.onBackground,
            accent = MaterialTheme.colorScheme.primary,
        )
    val glassStyleLabel =
        when (settings.effectiveReaderOverlayGlassStyle) {
            TtsPlayerGlassStyle.AUTO, TtsPlayerGlassStyle.FROSTED -> stringResource(UiR.string.tts_player_style_frosted_short)
            TtsPlayerGlassStyle.SOLID -> stringResource(UiR.string.tts_player_style_solid_short)
            TtsPlayerGlassStyle.LIQUID_GLASS -> stringResource(UiR.string.tts_player_style_liquid_short)
        }

    Scaffold(
        modifier = modifier,
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            ReaderTopBar(
                title = stringResource(UiR.string.about_developer_options),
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
            SettingsSectionLabel(stringResource(UiR.string.settings_dev_section_visuals), chrome)
            QuietGroupCard(chrome = chrome) {
                QuietSwitchRow(
                    title = stringResource(UiR.string.settings_dev_pbr_visuals_title),
                    subtitle = stringResource(UiR.string.settings_dev_pbr_visuals_sub),
                    checked = settings.developerPbrVisualsEnabled,
                    onCheckedChange = { enabled ->
                        onUpdateSettings { it.copy(developerPbrVisualsEnabled = enabled) }
                    },
                    chrome = chrome,
                )
                QuietHairlineDivider(chrome)
                QuietSwitchRow(
                    title = stringResource(UiR.string.settings_dev_rust_render_title),
                    subtitle = stringResource(UiR.string.settings_dev_rust_render_sub),
                    checked = settings.rustRenderEngineEnabled,
                    onCheckedChange = { enabled ->
                        onUpdateSettings { it.copy(rustRenderEngineEnabled = enabled) }
                    },
                    chrome = chrome,
                )
            }

            SettingsSectionLabel(stringResource(UiR.string.settings_section_pbr_dev), chrome)
            QuietGroupCard(chrome = chrome) {
                val modes =
                    listOf(
                        BookOpenShaderMode.AUTO,
                        BookOpenShaderMode.FULL,
                        BookOpenShaderMode.FAST,
                        BookOpenShaderMode.OFF,
                    )
                QuietSegmentedRow(
                    title = stringResource(UiR.string.settings_pbr_library_open_mode),
                    items =
                        listOf(
                            stringResource(UiR.string.settings_pbr_mode_auto),
                            stringResource(UiR.string.settings_pbr_mode_full),
                            stringResource(UiR.string.settings_pbr_mode_fast),
                            stringResource(UiR.string.settings_pbr_mode_off),
                        ),
                    selectedIndex = modes.indexOf(settings.pbrLibraryOpenMode).coerceAtLeast(0),
                    onSelect = { idx ->
                        onUpdateSettings { it.copy(pbrLibraryOpenMode = modes[idx]) }
                    },
                    chrome = chrome,
                )
                if (settings.pbrLibraryOpenMode == BookOpenShaderMode.AUTO) {
                    QuietHairlineDivider(chrome)
                    Column(modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = stringResource(UiR.string.settings_pbr_auto_threshold),
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.Medium,
                                color = chrome.ink,
                            )
                            Text(
                                text = "${settings.sanitizedPbrFullMinDurationMs} ms", // i18n-ignore
                                style = MaterialTheme.typography.labelMedium,
                                color = chrome.inkMuted,
                            )
                        }
                        val minMs = ReaderSettings.MIN_PBR_FULL_MIN_DURATION_MS.toFloat()
                        val maxMs = ReaderSettings.MAX_PBR_FULL_MIN_DURATION_MS.toFloat()
                        QuietThinSlider(
                            value = settings.sanitizedPbrFullMinDurationMs.toFloat(),
                            onValueChange = { v ->
                                val snapped = (v / PBR_THRESHOLD_STEP_MS).roundToInt() * PBR_THRESHOLD_STEP_MS.toInt()
                                onUpdateSettings { it.copy(pbrFullMinDurationMs = snapped) }
                            },
                            valueRange = minMs..maxMs,
                            chrome = chrome,
                        )
                        val systemScale = rememberSystemAnimatorDurationScale()
                        val effectiveOpenMs =
                            kotlin.math.round(settings.bookGridListDurationMs * systemScale).toInt()
                        val resolvedModeLabel =
                            if (effectiveOpenMs >= settings.sanitizedPbrFullMinDurationMs) {
                                stringResource(UiR.string.settings_pbr_mode_full)
                            } else {
                                stringResource(UiR.string.settings_pbr_mode_fast)
                            }
                        Text(
                            text =
                                stringResource(
                                    UiR.string.settings_pbr_effective_status,
                                    effectiveOpenMs,
                                    resolvedModeLabel,
                                ),
                            style = MaterialTheme.typography.bodySmall,
                            color = chrome.inkMuted,
                        )
                    }
                }
                QuietHairlineDivider(chrome)
                QuietSwitchRow(
                    title = stringResource(UiR.string.settings_pbr_detail_full),
                    subtitle = stringResource(UiR.string.settings_pbr_detail_full_sub),
                    checked = settings.pbrDetailFullEnabled,
                    onCheckedChange = { enabled ->
                        onUpdateSettings { it.copy(pbrDetailFullEnabled = enabled) }
                    },
                    chrome = chrome,
                )
                QuietHairlineDivider(chrome)
                QuietSwitchRow(
                    title = stringResource(UiR.string.settings_pbr_pom),
                    subtitle = stringResource(UiR.string.settings_pbr_pom_sub),
                    checked = settings.pbrPomEnabled,
                    onCheckedChange = { enabled ->
                        onUpdateSettings { it.copy(pbrPomEnabled = enabled) }
                    },
                    chrome = chrome,
                )
                QuietHairlineDivider(chrome)
                QuietSwitchRow(
                    title = stringResource(UiR.string.settings_pbr_page_lighting),
                    subtitle = stringResource(UiR.string.settings_pbr_page_lighting_sub),
                    checked = settings.pageLightingOverlayEnabled,
                    onCheckedChange = { enabled ->
                        onUpdateSettings { it.copy(pageLightingOverlayEnabled = enabled) }
                    },
                    chrome = chrome,
                )
            }

            SettingsSectionLabel(stringResource(UiR.string.settings_dev_section_other), chrome)
            QuietGroupCard(chrome = chrome) {
                QuietSettingsNavRow(
                    icon = Lucide.Sparkles,
                    title = stringResource(UiR.string.glass_studio_title),
                    subtitle = stringResource(UiR.string.settings_dev_liquid_glass_sub),
                    trailingValue = glassStyleLabel,
                    chrome = chrome,
                    onClick = onOpenGlassSettings,
                )
                QuietHairlineDivider(chrome)
                QuietSettingsNavRow(
                    icon = Lucide.Volume2,
                    title = stringResource(UiR.string.settings_tts),
                    subtitle = stringResource(UiR.string.settings_dev_tts_glass_sub),
                    chrome = chrome,
                    onClick = onOpenTtsSettings,
                )
                QuietHairlineDivider(chrome)
                QuietSwitchRow(
                    title = stringResource(UiR.string.about_developer_options),
                    subtitle = stringResource(UiR.string.settings_dev_master_sub),
                    checked = settings.developerOptionsEnabled,
                    onCheckedChange = { enabled ->
                        onUpdateSettings { it.copy(developerOptionsEnabled = enabled) }
                        if (!enabled) {
                            onBack()
                        }
                    },
                    chrome = chrome,
                )
            }

            Spacer(Modifier.height(spacing.lg))
        }
    }
}
