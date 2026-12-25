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
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Moon
import com.composables.icons.lucide.Sun
import com.linleon.reader.core.ui.components.QuietThinSlider
import com.linleon.reader.core.ui.theme.QuietChromeTokens
import com.linleon.reader.model.ReaderSettings
import kotlin.math.roundToInt

/**
 * Floating iOS Control Center-style vertical lighting capsule anchored to the left edge.
 * - Top round button: `A` (Auto / System brightness toggle)
 * - Middle vertical pill: continuous brightness scrub bar
 * - Bottom round button: Extra dim toggle (with compact dim-strength bar when enabled)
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
    val currentOnUpdate by rememberUpdatedState(onUpdateSettings)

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
            Surface(
                shape = RoundedCornerShape(topEnd = 18.dp, bottomEnd = 18.dp),
                color = chrome.surface.copy(alpha = 0.88f),
                border = BorderStroke(1.dp, chrome.borderSubtle),
                shadowElevation = 6.dp,
                modifier =
                    Modifier
                        .width(34.dp)
                        .height(54.dp)
                        .clickable { onExpandedChange(true) },
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = if (settings.extraDimEnabled) Lucide.Moon else Lucide.Sun,
                        contentDescription = "Open lighting control",
                        tint = if (settings.extraDimEnabled) chrome.accent else chrome.ink,
                        modifier = Modifier.size(18.dp),
                    )
                    if (settings.extraDimEnabled) {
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

        // Expanded iOS-style vertical lighting capsule.
        AnimatedVisibility(
            visible = expanded,
            enter = fadeIn() + scaleIn(initialScale = 0.88f),
            exit = fadeOut() + scaleOut(targetScale = 0.88f),
        ) {
            Row(
                verticalAlignment = Alignment.Bottom,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.padding(start = 12.dp),
            ) {
                Surface(
                    shape = RoundedCornerShape(30.dp),
                    color = chrome.surface.copy(alpha = 0.94f),
                    border = BorderStroke(1.dp, chrome.border),
                    modifier =
                        Modifier
                            .width(60.dp)
                            .shadow(12.dp, RoundedCornerShape(30.dp)),
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.padding(vertical = 9.dp, horizontal = 8.dp),
                    ) {
                        // Top round button: 'A' (Auto / System brightness)
                        Surface(
                            shape = CircleShape,
                            color =
                                if (useSystemBrightness) {
                                    chrome.accent
                                } else {
                                    chrome.card
                                },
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
                            Box(contentAlignment = Alignment.Center) {
                                Text(
                                    text = "A",
                                    fontSize = 16.sp,
                                    fontWeight = FontWeight.Bold,
                                    color =
                                        if (useSystemBrightness) {
                                            Color.White
                                        } else {
                                            chrome.ink
                                        },
                                )
                            }
                        }

                        // Middle tall vertical brightness scrub bar (iOS Control Center feel)
                        VerticalBrightnessBar(
                            fraction = draftBrightness.coerceIn(MIN_BRIGHT, 1f),
                            isAuto = useSystemBrightness,
                            chrome = chrome,
                            onScrub = { next ->
                                draftBrightness = next
                                currentOnUpdate { it.copy(brightnessOverride = next.coerceIn(MIN_BRIGHT, 1f)) }
                            },
                        )

                        // Bottom round button: Extra dim toggle
                        Surface(
                            shape = CircleShape,
                            color =
                                if (settings.extraDimEnabled) {
                                    chrome.accent
                                } else {
                                    chrome.card
                                },
                            border = BorderStroke(1.dp, chrome.borderSubtle),
                            modifier =
                                Modifier
                                    .size(42.dp)
                                    .clip(CircleShape)
                                    .clickable {
                                        currentOnUpdate { it.copy(extraDimEnabled = !it.extraDimEnabled) }
                                    },
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = Lucide.Moon,
                                    contentDescription = "Toggle extra dim",
                                    tint =
                                        if (settings.extraDimEnabled) {
                                            Color.White
                                        } else {
                                            chrome.ink
                                        },
                                    modifier = Modifier.size(18.dp),
                                )
                            }
                        }
                    }
                }

                // Compact side pill for Extra dim strength whenever Extra dim is active.
                AnimatedVisibility(visible = settings.extraDimEnabled) {
                    Surface(
                        shape = RoundedCornerShape(18.dp),
                        color = chrome.surface.copy(alpha = 0.94f),
                        border = BorderStroke(1.dp, chrome.border),
                        shadowElevation = 8.dp,
                        modifier = Modifier.width(156.dp),
                    ) {
                        Column(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Text(
                                    text = "Extra dim",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = chrome.ink,
                                    fontWeight = FontWeight.SemiBold,
                                )
                                Text(
                                    text = "${(draftDim * 100f).roundToInt()}%",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = chrome.inkMuted,
                                )
                            }
                            QuietThinSlider(
                                value = draftDim,
                                onValueChange = {
                                    draftDim = it
                                    currentOnUpdate { cur ->
                                        cur.copy(
                                            extraDimLevel =
                                                it.coerceIn(
                                                    ReaderSettings.MIN_EXTRA_DIM_LEVEL,
                                                    ReaderSettings.MAX_EXTRA_DIM_LEVEL,
                                                ),
                                        )
                                    }
                                },
                                chrome = chrome,
                                valueRange = ReaderSettings.MIN_EXTRA_DIM_LEVEL..ReaderSettings.MAX_EXTRA_DIM_LEVEL,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun VerticalBrightnessBar(
    fraction: Float,
    isAuto: Boolean,
    chrome: QuietChromeTokens,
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
                        val next = (1f - (offset.y / heightPx)).coerceIn(MIN_BRIGHT, 1f)
                        currentOnScrub(next)
                    }
                }.pointerInput(Unit) {
                    detectVerticalDragGestures { change, _ ->
                        change.consume()
                        val next = (1f - (change.position.y / heightPx)).coerceIn(MIN_BRIGHT, 1f)
                        currentOnScrub(next)
                    }
                },
        contentAlignment = Alignment.BottomCenter,
    ) {
        Box(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .fillMaxHeight(fraction.coerceIn(0.06f, 1f))
                    .background(if (isAuto) chrome.accent.copy(alpha = 0.45f) else chrome.accent.copy(alpha = 0.90f)),
        )
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(2.dp),
            modifier = Modifier.padding(bottom = 10.dp),
        ) {
            Icon(
                imageVector = Lucide.Sun,
                contentDescription = "Brightness",
                tint = if (fraction > 0.25f && !isAuto) Color.White else chrome.ink,
                modifier = Modifier.size(16.dp),
            )
            if (!isAuto) {
                Text(
                    text = "${(fraction * 100f).roundToInt()}%",
                    fontSize = 9.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = if (fraction > 0.25f) Color.White else chrome.inkMuted,
                )
            }
        }
    }
}

private const val DEFAULT_FLOAT_BRIGHTNESS = 0.5f
private const val MIN_BRIGHT = 0.01f
