package com.linleon.reader.feature.reader

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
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
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import com.linleon.reader.core.ui.theme.LocalReaderIsDark
import com.linleon.reader.core.ui.theme.QuietReaderPalettes
import com.linleon.reader.core.ui.theme.ReaderThemeResolver
import com.linleon.reader.feature.reader.style.readerBackgroundTexture
import com.linleon.reader.model.BackgroundTexture
import com.linleon.reader.model.CustomThemePreset
import com.linleon.reader.model.ReaderSettings
import com.linleon.reader.model.ReaderThemePreset
import java.util.UUID
import kotlin.math.roundToInt

private enum class ThemeAction { SYSTEM, LIGHT, SEPIA, NIGHT, OLED, CUSTOM, SAVED, EDIT }

private data class ThemeChoice(
    val name: String,
    val paper: String,
    val ink: String,
    val accent: String,
    val action: ThemeAction,
    val savedId: String? = null,
)

private val curatedChoices =
    listOf(
        ThemeChoice("Mist", "#EEE8DE", "#4A4D54", "#AAB5BE", ThemeAction.CUSTOM),
        ThemeChoice("Oat", "#DCCFBE", "#4E463E", "#8C98A0", ThemeAction.CUSTOM),
        ThemeChoice("Old paper", "#F4F0E7", "#342F2B", "#707A7D", ThemeAction.CUSTOM),
        ThemeChoice("Sage", "#F2EDE3", "#3C413E", "#8E9985", ThemeAction.CUSTOM),
        ThemeChoice("Rose clay", "#E3D7CE", "#574D49", "#B59B94", ThemeAction.CUSTOM),
        ThemeChoice("Ink Night", "#2C3439", "#EFEAE2", "#A59E95", ThemeAction.CUSTOM),
    )

/** Compact reader appearance controls with tactile texture previews in the active reader colors. */
@Composable
internal fun ReaderThemeTabContent(
    settings: ReaderSettings,
    onUpdateSettings: ((ReaderSettings) -> ReaderSettings) -> Unit,
) {
    val appDark = LocalReaderIsDark.current
    val active = remember(settings, appDark) { ReaderThemeResolver.resolve(settings, appDark) }
    var editorOpen by remember { mutableStateOf(false) }
    var draftName by remember { mutableStateOf("My paper") }
    var draftPaper by remember(settings) { mutableStateOf(settings.customBackgroundHex) }
    var draftInk by remember(settings) { mutableStateOf(settings.customTextHex) }

    val builtIns =
        listOf(
            ThemeChoice("System", active.backgroundHex, active.textHex, "#8C98A0", ThemeAction.SYSTEM),
            ThemeChoice("Light", "#FFFFFF", "#1A1A1A", "#AAB5BE", ThemeAction.LIGHT),
            ThemeChoice("Sepia", "#F6EFE0", "#3D3024", "#A28A66", ThemeAction.SEPIA),
            ThemeChoice("Night", "#1F2124", "#E2E4E8", "#A3B1BA", ThemeAction.NIGHT),
            ThemeChoice("OLED", "#000000", "#D8D8D8", "#707A7D", ThemeAction.OLED),
        )
    val editTile = ThemeChoice("Edit", active.backgroundHex, active.textHex, "#AAB5BE", ThemeAction.EDIT)
    val choices = builtIns + curatedChoices + editTile

    Column(verticalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
        choices.chunked(3).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                row.forEach { choice ->
                    val selected =
                        when (choice.action) {
                            ThemeAction.SYSTEM -> settings.followSystemTheme
                            ThemeAction.LIGHT -> !settings.followSystemTheme && settings.themePreset == ReaderThemePreset.LIGHT
                            ThemeAction.SEPIA -> !settings.followSystemTheme && settings.themePreset == ReaderThemePreset.WARM_SEPIA
                            ThemeAction.NIGHT -> !settings.followSystemTheme && settings.themePreset == ReaderThemePreset.DARK_GRAY
                            ThemeAction.OLED -> !settings.followSystemTheme && settings.themePreset == ReaderThemePreset.OLED_TRUE_BLACK
                            ThemeAction.CUSTOM ->
                                !settings.followSystemTheme && settings.themePreset == ReaderThemePreset.CUSTOM &&
                                    settings.activeCustomPresetId == null && settings.customBackgroundHex.equals(choice.paper, true) &&
                                    settings.customTextHex.equals(choice.ink, true)
                            ThemeAction.SAVED -> settings.activeCustomPresetId == choice.savedId
                            ThemeAction.EDIT -> editorOpen
                        }
                    ThemeChoiceCard(choice, selected, appDark, Modifier.weight(1f)) {
                        when (choice.action) {
                            ThemeAction.SYSTEM ->
                                onUpdateSettings {
                                    it.copy(followSystemTheme = true, activeCustomPresetId = null)
                                }
                            ThemeAction.LIGHT ->
                                onUpdateSettings {
                                    it.copy(
                                        followSystemTheme = false,
                                        themePreset = ReaderThemePreset.LIGHT,
                                        activeCustomPresetId = null,
                                    )
                                }
                            ThemeAction.SEPIA ->
                                onUpdateSettings {
                                    it.copy(
                                        followSystemTheme = false,
                                        themePreset = ReaderThemePreset.WARM_SEPIA,
                                        activeCustomPresetId = null,
                                    )
                                }
                            ThemeAction.NIGHT ->
                                onUpdateSettings {
                                    it.copy(
                                        followSystemTheme = false,
                                        themePreset = ReaderThemePreset.DARK_GRAY,
                                        activeCustomPresetId = null,
                                    )
                                }
                            ThemeAction.OLED ->
                                onUpdateSettings {
                                    it.copy(
                                        followSystemTheme = false,
                                        themePreset = ReaderThemePreset.OLED_TRUE_BLACK,
                                        activeCustomPresetId = null,
                                    )
                                }
                            ThemeAction.CUSTOM ->
                                onUpdateSettings {
                                    it.copy(
                                        themePreset = ReaderThemePreset.CUSTOM,
                                        followSystemTheme = false,
                                        customBackgroundHex = choice.paper,
                                        customTextHex = choice.ink,
                                        activeCustomPresetId = null,
                                    )
                                }
                            ThemeAction.SAVED ->
                                onUpdateSettings {
                                    it.copy(
                                        themePreset = ReaderThemePreset.CUSTOM,
                                        followSystemTheme = false,
                                        customBackgroundHex = choice.paper,
                                        customTextHex = choice.ink,
                                        activeCustomPresetId = choice.savedId,
                                    )
                                }
                            ThemeAction.EDIT -> {
                                draftPaper = active.backgroundHex
                                draftInk = active.textHex
                                editorOpen = !editorOpen
                            }
                        }
                    }
                }
                repeat(3 - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }

        if (settings.savedThemePresets.isNotEmpty()) {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                items(settings.savedThemePresets) { saved ->
                    val choice = ThemeChoice(saved.name, saved.backgroundHex, saved.textHex, "#8C98A0", ThemeAction.SAVED, saved.id)
                    ThemeChoiceCard(choice, settings.activeCustomPresetId == saved.id, appDark, Modifier.width(118.dp)) {
                        onUpdateSettings {
                            it.copy(
                                themePreset = ReaderThemePreset.CUSTOM,
                                followSystemTheme = false,
                                customBackgroundHex = saved.backgroundHex,
                                customTextHex = saved.textHex,
                                activeCustomPresetId = saved.id,
                            )
                        }
                    }
                }
            }
        }

        if (editorOpen) {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                OutlinedTextField(
                    draftName,
                    { draftName = it },
                    label = { Text("Name") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(draftPaper, {
                    draftPaper = it
                }, label = { Text("Paper · #RRGGBB") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(
                    draftInk,
                    { draftInk = it },
                    label = { Text("Ink · #RRGGBB") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Row(horizontalArrangement = Arrangement.End, modifier = Modifier.fillMaxWidth()) {
                    val validDraft =
                        ReaderSettings.isValidHexColor(draftPaper) && ReaderSettings.isValidHexColor(draftInk)
                    TextButton(
                        enabled = validDraft,
                        onClick = {
                            onUpdateSettings {
                                it.copy(
                                    themePreset = ReaderThemePreset.CUSTOM,
                                    followSystemTheme = false,
                                    customBackgroundHex = draftPaper.uppercase(),
                                    customTextHex = draftInk.uppercase(),
                                    activeCustomPresetId = null,
                                )
                            }
                        },
                    ) { Text("Apply") }
                    TextButton(
                        enabled = validDraft,
                        onClick = {
                            val item =
                                CustomThemePreset(
                                    UUID.randomUUID().toString(),
                                    draftName.trim().ifBlank { "My paper" },
                                    draftPaper.uppercase(),
                                    draftInk.uppercase(),
                                )
                            onUpdateSettings {
                                it.copy(
                                    themePreset = ReaderThemePreset.CUSTOM,
                                    followSystemTheme = false,
                                    customBackgroundHex = item.backgroundHex,
                                    customTextHex = item.textHex,
                                    savedThemePresets = it.savedThemePresets + item,
                                    activeCustomPresetId = item.id,
                                )
                            }
                            editorOpen = false
                        },
                    ) { Text("Save") }
                    if (settings.activeCustomPresetId != null) {
                        TextButton(onClick = {
                            onUpdateSettings {
                                it.copy(
                                    savedThemePresets = it.savedThemePresets.filterNot { item -> item.id == settings.activeCustomPresetId },
                                    activeCustomPresetId = null,
                                )
                            }
                        }) { Text("Delete") }
                    }
                }
            }
        }

        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text("Texture", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
            LazyRow(horizontalArrangement = Arrangement.spacedBy(7.dp), modifier = Modifier.fillMaxWidth()) {
                items(BackgroundTexture.entries) { texture ->
                    val selected = settings.backgroundTexture == texture
                    Surface(
                        modifier =
                            Modifier.width(84.dp).clip(RoundedCornerShape(11.dp)).clickable {
                                onUpdateSettings { it.copy(backgroundTexture = texture) }
                            },
                        shape = RoundedCornerShape(11.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                        border =
                            BorderStroke(
                                if (selected) 1.5.dp else 1.dp,
                                if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
                            ),
                    ) {
                        Column(modifier = Modifier.padding(4.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                            Box(
                                Modifier
                                    .fillMaxWidth()
                                    .height(42.dp)
                                    .clip(RoundedCornerShape(8.dp))
                                    .readerBackgroundTexture(
                                        active.backgroundColor,
                                        texture,
                                        settings.sanitizedTextureIntensity,
                                        active.isDark,
                                    ),
                            )
                            Text(
                                if (texture == BackgroundTexture.NONE) "Plain" else texture.label,
                                style = MaterialTheme.typography.labelSmall,
                                maxLines = 1,
                                modifier = Modifier.padding(top = 3.dp),
                            )
                        }
                    }
                }
            }
            var intensity by remember(settings.sanitizedTextureIntensity) { mutableFloatStateOf(settings.sanitizedTextureIntensity) }
            if (settings.backgroundTexture != BackgroundTexture.NONE) {
                Slider(
                    value = intensity,
                    onValueChange = { intensity = it },
                    onValueChangeFinished = {
                        val value = intensity
                        onUpdateSettings { it.copy(backgroundTextureIntensity = value) }
                    },
                    valueRange = ReaderSettings.MIN_TEXTURE_INTENSITY..ReaderSettings.MAX_TEXTURE_INTENSITY,
                )
            }
        }

        val useSystemBrightness = settings.brightnessOverride == null
        var brightness by remember(settings.brightnessOverride) {
            mutableFloatStateOf(settings.brightnessOverride ?: 0.5f)
        }
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = if (useSystemBrightness) "Brightness · System" else "Brightness · ${(brightness * 100).roundToInt()}%",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                FilterChip(
                    selected = useSystemBrightness,
                    onClick = {
                        onUpdateSettings { current ->
                            current.copy(brightnessOverride = if (useSystemBrightness) brightness.coerceIn(0.01f, 1f) else null)
                        }
                    },
                    label = { Text("System") },
                )
            }
            Slider(
                value = brightness,
                onValueChange = {
                    brightness = it
                    onUpdateSettings { current ->
                        current.copy(brightnessOverride = it.coerceIn(0.01f, 1f))
                    }
                },
                valueRange = 0.01f..1f,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

@Composable
private fun ThemeChoiceCard(
    choice: ThemeChoice,
    selected: Boolean,
    appDark: Boolean,
    modifier: Modifier,
    onClick: () -> Unit,
) {
    val rawPaper = QuietReaderPalettes.parseHexColor(choice.paper)
    val paper =
        if (appDark && !choice.paper.equals("#000000", true) && !choice.paper.equals("#1F2124", true)) {
            rawPaper.copy(alpha = 0.78f)
        } else {
            rawPaper
        }
    Surface(
        modifier = modifier.height(62.dp).clickable(onClick = onClick),
        shape = RoundedCornerShape(11.dp),
        color = paper,
        border =
            BorderStroke(
                if (selected) 2.dp else 1.dp,
                if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
            ),
    ) {
        Column(modifier = Modifier.padding(horizontal = 7.dp, vertical = 5.dp), verticalArrangement = Arrangement.SpaceBetween) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    choice.name,
                    color = QuietReaderPalettes.parseHexColor(choice.ink),
                    style = MaterialTheme.typography.bodyMedium.copy(fontFamily = FontFamily.Serif),
                    maxLines = 1,
                    modifier = Modifier.weight(1f),
                )
                if (selected) Text("✓", color = QuietReaderPalettes.parseHexColor(choice.ink), style = MaterialTheme.typography.labelMedium)
            }
            Surface(
                modifier = Modifier.size(width = 20.dp, height = 4.dp),
                shape = CircleShape,
                color = QuietReaderPalettes.parseHexColor(choice.accent),
            ) {}
        }
    }
}
