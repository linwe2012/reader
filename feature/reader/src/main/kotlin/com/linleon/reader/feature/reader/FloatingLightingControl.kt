package com.linleon.reader.feature.reader

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.composables.icons.lucide.Flame
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Moon
import com.composables.icons.lucide.Sun
import com.linleon.reader.core.ui.components.LocalQuietGlassEnabled
import com.linleon.reader.core.ui.components.QuietGlassSurface
import com.linleon.reader.core.ui.theme.QuietChromeTokens
import com.linleon.reader.model.ReaderSettings
import kotlin.math.roundToInt
import com.linleon.reader.core.ui.R as UiR

/**
 * Floating vertical lighting capsules anchored to the left edge with the reader UI:
 * - Brightness capsule: vertical brightness scrub bar + bottom `A` (Auto / System brightness toggle).
 * - Extra dim capsule: vertical dim-strength scrub bar + bottom round Extra dim toggle.
 * - Night mode capsule: vertical warm-tint scrub bar + bottom round blue-light filter toggle.
 */
@Composable
internal fun FloatingLightingControl(
    settings: ReaderSettings,
    chrome: QuietChromeTokens,
    expanded: Boolean,
    onExpandedChange: (Boolean) -> Unit,
    onUpdateSettings: ((ReaderSettings) -> ReaderSettings) -> Unit,
    modifier: Modifier = Modifier,
) {
    val useSystemBrightness = settings.brightnessOverride == null
    var draftBrightness by remember(settings.brightnessOverride) {
        mutableFloatStateOf(settings.brightnessOverride ?: DEFAULT_FLOAT_BRIGHTNESS)
    }
    var draftDim by remember(settings.sanitizedExtraDimLevel) {
        mutableFloatStateOf(settings.sanitizedExtraDimLevel)
    }
    var draftWarmth by remember(settings.sanitizedNightWarmthLevel) {
        mutableFloatStateOf(settings.sanitizedNightWarmthLevel)
    }
    val currentOnUpdate by rememberUpdatedState(onUpdateSettings)
    val minDim = ReaderSettings.MIN_EXTRA_DIM_LEVEL
    val maxDim = ReaderSettings.MAX_EXTRA_DIM_LEVEL
    val dimFraction = ((draftDim - minDim) / (maxDim - minDim)).coerceIn(0f, 1f)
    val minWarmth = ReaderSettings.MIN_NIGHT_WARMTH_LEVEL
    val maxWarmth = ReaderSettings.MAX_NIGHT_WARMTH_LEVEL
    val warmthFraction = ((draftWarmth - minWarmth) / (maxWarmth - minWarmth)).coerceIn(0f, 1f)
    val anyFilterActive = settings.extraDimEnabled || settings.nightWarmthEnabled

    // Full-screen invisible tap catcher only while expanded so outside taps collapse cleanly.
    if (expanded) {
        Box(
            modifier =
                Modifier
                    .fillMaxSize()
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                    ) { onExpandedChange(false) },
        )
    }

    Box(modifier = modifier, contentAlignment = Alignment.CenterStart) {
        // Collapsed slim left-edge handle pill.
        AnimatedVisibility(
            visible = !expanded,
            enter = fadeIn(),
            exit = fadeOut(),
        ) {
            val glassEnabled = LocalQuietGlassEnabled.current
            val handleShape = RoundedCornerShape(topEnd = 18.dp, bottomEnd = 18.dp)
            QuietGlassSurface(
                chrome = chrome,
                shape = handleShape,
                color = if (glassEnabled) chrome.surface else chrome.surface.copy(alpha = 0.88f),
                border = BorderStroke(1.dp, chrome.borderSubtle),
                shadowElevation = 6.dp,
                modifier =
                    Modifier
                        .width(34.dp)
                        .height(54.dp)
                        .clip(handleShape)
                        .clickable { onExpandedChange(true) },
            ) {
                Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector =
                            when {
                                settings.extraDimEnabled -> Lucide.Moon
                                settings.nightWarmthEnabled -> Lucide.Flame
                                else -> Lucide.Sun
                            },
                        contentDescription = stringResource(UiR.string.reader_lighting_open_cd),
                        tint = if (anyFilterActive) chrome.accent else chrome.ink,
                        modifier = Modifier.size(18.dp),
                    )
                    if (anyFilterActive) {
                        Box(
                            modifier =
                                Modifier
                                    .align(Alignment.TopEnd)
                                    .padding(top = 8.dp, end = 6.dp)
                                    .size(6.dp)
                                    .clip(CircleShape)
                                    .background(chrome.accent),
                        )
                    }
                }
            }
        }

        // Expanded twin vertical capsules (Brightness + Extra dim).
        AnimatedVisibility(
            visible = expanded,
            enter = fadeIn() + scaleIn(initialScale = 0.88f),
            exit = fadeOut() + scaleOut(targetScale = 0.88f),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.padding(start = 12.dp),
            ) {
                val glassEnabled = LocalQuietGlassEnabled.current
                // Capsule 1: Vertical Brightness scrub bar + Auto ('A') toggle button
                QuietGlassSurface(
                    chrome = chrome,
                    shape = RoundedCornerShape(30.dp),
                    color = if (glassEnabled) chrome.surface else chrome.surface.copy(alpha = 0.94f),
                    border = BorderStroke(1.dp, chrome.border),
                    shadowElevation = 12.dp,
                    modifier = Modifier.width(60.dp),
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.fillMaxWidth().padding(vertical = 9.dp, horizontal = 8.dp),
                    ) {
                        VerticalCapsuleScrubBar(
                            fraction = draftBrightness.coerceIn(MIN_BRIGHT, 1f),
                            isDimmed = useSystemBrightness,
                            icon = Lucide.Sun,
                            contentDescription = stringResource(UiR.string.reader_theme_brightness),
                            label =
                                if (useSystemBrightness) {
                                    null
                                } else {
                                    "${(draftBrightness.coerceIn(MIN_BRIGHT, 1f) * 100f).roundToInt()}%"
                                },
                            chrome = chrome,
                            onScrub = { ratio ->
                                val next = ratio.coerceIn(MIN_BRIGHT, 1f)
                                draftBrightness = next
                                currentOnUpdate { it.copy(brightnessOverride = next) }
                            },
                        )

                        Surface(
                            shape = CircleShape,
                            color = if (useSystemBrightness) chrome.accent else chrome.card,
                            border = BorderStroke(1.dp, chrome.borderSubtle),
                            modifier =
                                Modifier
                                    .size(42.dp)
                                    .clip(CircleShape)
                                    .clickable {
                                        currentOnUpdate { cur ->
                                            cur.copy(
                                                brightnessOverride =
                                                    if (useSystemBrightness) {
                                                        draftBrightness.coerceIn(MIN_BRIGHT, 1f)
                                                    } else {
                                                        null
                                                    },
                                            )
                                        }
                                    },
                        ) {
                            Box(
                                modifier = Modifier.fillMaxSize(),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    text = "A", // i18n-ignore
                                    fontSize = 16.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = if (useSystemBrightness) Color.White else chrome.ink,
                                )
                            }
                        }
                    }
                }

                // Capsule 2: Vertical Extra dim strength bar + Extra dim toggle button
                QuietGlassSurface(
                    chrome = chrome,
                    shape = RoundedCornerShape(30.dp),
                    color = if (glassEnabled) chrome.surface else chrome.surface.copy(alpha = 0.94f),
                    border = BorderStroke(1.dp, chrome.border),
                    shadowElevation = 12.dp,
                    modifier = Modifier.width(60.dp),
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.fillMaxWidth().padding(vertical = 9.dp, horizontal = 8.dp),
                    ) {
                        VerticalCapsuleScrubBar(
                            fraction = dimFraction,
                            isDimmed = !settings.extraDimEnabled,
                            icon = Lucide.Moon,
                            contentDescription = stringResource(UiR.string.settings_extra_dim),
                            label =
                                if (settings.extraDimEnabled) {
                                    "${(draftDim * 100f).roundToInt()}%"
                                } else {
                                    null
                                },
                            chrome = chrome,
                            onScrub = { ratio ->
                                val next =
                                    (minDim + ratio.coerceIn(0f, 1f) * (maxDim - minDim))
                                        .coerceIn(minDim, maxDim)
                                draftDim = next
                                currentOnUpdate { cur ->
                                    cur.copy(
                                        extraDimEnabled = true,
                                        extraDimLevel = next,
                                    )
                                }
                            },
                        )

                        Surface(
                            shape = CircleShape,
                            color = if (settings.extraDimEnabled) chrome.accent else chrome.card,
                            border = BorderStroke(1.dp, chrome.borderSubtle),
                            modifier =
                                Modifier
                                    .size(42.dp)
                                    .clip(CircleShape)
                                    .clickable {
                                        currentOnUpdate { it.copy(extraDimEnabled = !it.extraDimEnabled) }
                                    },
                        ) {
                            Box(
                                modifier = Modifier.fillMaxSize(),
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(
                                    imageVector = Lucide.Moon,
                                    contentDescription = stringResource(UiR.string.reader_lighting_toggle_extra_dim_cd),
                                    tint = if (settings.extraDimEnabled) Color.White else chrome.ink,
                                    modifier = Modifier.size(18.dp),
                                )
                            }
                        }
                    }
                }

                // Capsule 3: Vertical Night mode (blue-light warmth) bar + toggle button
                QuietGlassSurface(
                    chrome = chrome,
                    shape = RoundedCornerShape(30.dp),
                    color = if (glassEnabled) chrome.surface else chrome.surface.copy(alpha = 0.94f),
                    border = BorderStroke(1.dp, chrome.border),
                    shadowElevation = 12.dp,
                    modifier = Modifier.width(60.dp),
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.fillMaxWidth().padding(vertical = 9.dp, horizontal = 8.dp),
                    ) {
                        VerticalCapsuleScrubBar(
                            fraction = warmthFraction,
                            isDimmed = !settings.nightWarmthEnabled,
                            icon = Lucide.Flame,
                            contentDescription = stringResource(UiR.string.settings_night_warmth),
                            label =
                                if (settings.nightWarmthEnabled) {
                                    "${(draftWarmth * 100f).roundToInt()}%"
                                } else {
                                    null
                                },
                            chrome = chrome,
                            fillColor = NIGHT_WARMTH_ACCENT,
                            onScrub = { ratio ->
                                val next =
                                    (minWarmth + ratio.coerceIn(0f, 1f) * (maxWarmth - minWarmth))
                                        .coerceIn(minWarmth, maxWarmth)
                                draftWarmth = next
                                currentOnUpdate { cur ->
                                    cur.copy(
                                        nightWarmthEnabled = true,
                                        nightWarmthLevel = next,
                                    )
                                }
                            },
                        )

                        Surface(
                            shape = CircleShape,
                            color = if (settings.nightWarmthEnabled) NIGHT_WARMTH_ACCENT else chrome.card,
                            border = BorderStroke(1.dp, chrome.borderSubtle),
                            modifier =
                                Modifier
                                    .size(42.dp)
                                    .clip(CircleShape)
                                    .clickable {
                                        currentOnUpdate { it.copy(nightWarmthEnabled = !it.nightWarmthEnabled) }
                                    },
                        ) {
                            Box(
                                modifier = Modifier.fillMaxSize(),
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(
                                    imageVector = Lucide.Flame,
                                    contentDescription = stringResource(UiR.string.reader_lighting_toggle_warmth_cd),
                                    tint = if (settings.nightWarmthEnabled) Color.White else chrome.ink,
                                    modifier = Modifier.size(18.dp),
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun VerticalCapsuleScrubBar(
    fraction: Float,
    isDimmed: Boolean,
    icon: ImageVector,
    contentDescription: String,
    label: String?,
    chrome: QuietChromeTokens,
    fillColor: Color = chrome.accent,
    onScrub: (Float) -> Unit,
) {
    var heightPx by remember { mutableFloatStateOf(1f) }
    val currentOnScrub by rememberUpdatedState(onScrub)

    Box(
        modifier =
            Modifier
                .width(42.dp)
                .height(164.dp)
                .clip(RoundedCornerShape(21.dp))
                .background(chrome.card)
                .onSizeChanged { heightPx = it.height.toFloat().coerceAtLeast(1f) }
                .pointerInput(Unit) {
                    detectTapGestures { offset ->
                        currentOnScrub((1f - (offset.y / heightPx)).coerceIn(0f, 1f))
                    }
                }.pointerInput(Unit) {
                    detectVerticalDragGestures { change, _ ->
                        change.consume()
                        currentOnScrub((1f - (change.position.y / heightPx)).coerceIn(0f, 1f))
                    }
                },
        contentAlignment = Alignment.BottomCenter,
    ) {
        Box(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .fillMaxHeight(fraction.coerceIn(0.06f, 1f))
                    .background(if (isDimmed) fillColor.copy(alpha = 0.40f) else fillColor.copy(alpha = 0.90f)),
        )
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(2.dp),
            modifier = Modifier.padding(bottom = 10.dp),
        ) {
            Icon(
                imageVector = icon,
                contentDescription = contentDescription,
                tint = if (fraction > 0.25f && !isDimmed) Color.White else chrome.ink,
                modifier = Modifier.size(16.dp),
            )
            if (label != null) {
                Text(
                    text = label,
                    fontSize = 9.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = if (fraction > 0.25f && !isDimmed) Color.White else chrome.inkMuted,
                )
            }
        }
    }
}

private const val DEFAULT_FLOAT_BRIGHTNESS = 0.5f
private const val MIN_BRIGHT = 0.01f
private val NIGHT_WARMTH_ACCENT = Color(0xFFD9822B)
