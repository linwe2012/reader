package com.linleon.reader.core.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.linleon.reader.core.ui.theme.QuietChromeTokens
import com.linleon.reader.core.ui.theme.QuietReaderPalettes
import java.util.Locale
import kotlin.math.roundToInt
import com.linleon.reader.core.ui.R as UiR

/**
 * Visual 2D Saturation × Brightness + Hue spectrum color picker matching the Quiet Reader aesthetic.
 * Preserves hue across low-saturation / low-value drags and emits normalized `#RRGGBB` hex colors.
 */
@Composable
fun QuietHsvColorPicker(
    hexColor: String,
    onColorChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    chrome: QuietChromeTokens = rememberMaterialQuietChrome(),
) {
    val initialHsv = remember { hexToHsv(hexColor) }
    var hue by remember { mutableFloatStateOf(initialHsv[0]) }
    var saturation by remember { mutableFloatStateOf(initialHsv[1]) }
    var value by remember { mutableFloatStateOf(initialHsv[2]) }

    LaunchedEffect(hexColor) {
        val currentPickerHex = hsvToHex(hue, saturation, value)
        if (!currentPickerHex.equals(hexColor, ignoreCase = true)) {
            val next = hexToHsv(hexColor)
            if (next[1] > MIN_HUE_PRESERVE_THRESHOLD && next[2] > MIN_HUE_PRESERVE_THRESHOLD) {
                hue = next[0]
            }
            saturation = next[1]
            value = next[2]
        }
    }

    val previewColor =
        remember(hue, saturation, value) {
            Color(android.graphics.Color.HSVToColor(floatArrayOf(hue, saturation, value)))
        }
    val previewHex = remember(hue, saturation, value) { hsvToHex(hue, saturation, value) }

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        QuietSaturationValuePlane(
            hue = hue,
            saturation = saturation,
            value = value,
            borderColor = chrome.border,
            onChange = { nextSat, nextVal ->
                saturation = nextSat
                value = nextVal
                onColorChange(hsvToHex(hue, nextSat, nextVal))
            },
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = stringResource(UiR.string.theme_studio_hue),
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.Medium,
                color = chrome.inkMuted,
            )
            Row(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    modifier =
                        Modifier
                            .size(14.dp)
                            .clip(CircleShape)
                            .background(previewColor)
                            .border(0.75.dp, chrome.border, CircleShape),
                )
                Text(
                    text = "$previewHex · ${hue.roundToInt()}°",
                    style = MaterialTheme.typography.labelSmall,
                    color = chrome.inkMuted,
                )
            }
        }
        QuietHueSpectrumSlider(
            hue = hue,
            borderColor = chrome.border,
            onHueChange = { nextHue ->
                hue = nextHue
                onColorChange(hsvToHex(nextHue, saturation, value))
            },
        )
    }
}

@Composable
private fun QuietSaturationValuePlane(
    hue: Float,
    saturation: Float,
    value: Float,
    borderColor: Color,
    onChange: (Float, Float) -> Unit,
    modifier: Modifier = Modifier,
) {
    val currentOnChange by rememberUpdatedState(onChange)
    var widthPx by remember { mutableFloatStateOf(1f) }
    var heightPx by remember { mutableFloatStateOf(1f) }
    val pureHueColor = remember(hue) { Color(android.graphics.Color.HSVToColor(floatArrayOf(hue, 1f, 1f))) }
    val selectedColor =
        remember(hue, saturation, value) {
            Color(android.graphics.Color.HSVToColor(floatArrayOf(hue, saturation, value)))
        }

    Canvas(
        modifier =
            modifier
                .fillMaxWidth()
                .height(160.dp)
                .clip(RoundedCornerShape(12.dp))
                .border(1.dp, borderColor, RoundedCornerShape(12.dp))
                .onSizeChanged {
                    widthPx = it.width.toFloat().coerceAtLeast(1f)
                    heightPx = it.height.toFloat().coerceAtLeast(1f)
                }.pointerInput(Unit) {
                    detectTapGestures { offset ->
                        val nextSat = (offset.x / widthPx).coerceIn(0f, 1f)
                        val nextVal = (1f - offset.y / heightPx).coerceIn(0f, 1f)
                        currentOnChange(nextSat, nextVal)
                    }
                }.pointerInput(Unit) {
                    detectDragGestures { change, _ ->
                        change.consume()
                        val nextSat = (change.position.x / widthPx).coerceIn(0f, 1f)
                        val nextVal = (1f - change.position.y / heightPx).coerceIn(0f, 1f)
                        currentOnChange(nextSat, nextVal)
                    }
                },
    ) {
        drawRect(brush = Brush.horizontalGradient(listOf(Color.White, pureHueColor)))
        drawRect(brush = Brush.verticalGradient(listOf(Color.Transparent, Color.Black)))

        val thumbX = saturation.coerceIn(0f, 1f) * size.width
        val thumbY = (1f - value.coerceIn(0f, 1f)) * size.height
        val radius = 11.dp.toPx()
        drawCircle(
            color = Color.Black.copy(alpha = 0.28f),
            radius = radius + 1.5.dp.toPx(),
            center = Offset(thumbX, thumbY + 1.dp.toPx()),
        )
        drawCircle(
            color = selectedColor,
            radius = radius,
            center = Offset(thumbX, thumbY),
        )
        drawCircle(
            color = Color.White,
            radius = radius,
            center = Offset(thumbX, thumbY),
            style = Stroke(width = 2.5.dp.toPx()),
        )
    }
}

@Composable
private fun QuietHueSpectrumSlider(
    hue: Float,
    borderColor: Color,
    onHueChange: (Float) -> Unit,
    modifier: Modifier = Modifier,
) {
    val currentOnHueChange by rememberUpdatedState(onHueChange)
    var widthPx by remember { mutableFloatStateOf(1f) }
    val clampedHue = hue.coerceIn(0f, MAX_HUE_DEGREES)
    val selectedHueColor =
        remember(clampedHue) {
            Color(android.graphics.Color.HSVToColor(floatArrayOf(clampedHue, 1f, 1f)))
        }
    val spectrumColors =
        remember {
            listOf(
                Color(0xFFFF0000),
                Color(0xFFFFFF00),
                Color(0xFF00FF00),
                Color(0xFF00FFFF),
                Color(0xFF0000FF),
                Color(0xFFFF00FF),
                Color(0xFFFF0000),
            )
        }

    Canvas(
        modifier =
            modifier
                .fillMaxWidth()
                .height(34.dp)
                .onSizeChanged { widthPx = it.width.toFloat().coerceAtLeast(1f) }
                .pointerInput(Unit) {
                    detectTapGestures { offset ->
                        currentOnHueChange(((offset.x / widthPx).coerceIn(0f, 1f)) * MAX_HUE_DEGREES)
                    }
                }.pointerInput(Unit) {
                    detectHorizontalDragGestures { change, _ ->
                        change.consume()
                        currentOnHueChange(((change.position.x / widthPx).coerceIn(0f, 1f)) * MAX_HUE_DEGREES)
                    }
                },
    ) {
        val barHeight = 14.dp.toPx()
        val thumbRadius = 11.dp.toPx()
        val startX = thumbRadius
        val endX = (size.width - thumbRadius).coerceAtLeast(startX + 1f)
        val centerY = size.height / 2f
        val thumbX = startX + (endX - startX) * (clampedHue / MAX_HUE_DEGREES)
        val corner = CornerRadius(barHeight / 2f, barHeight / 2f)

        drawRoundRect(
            brush = Brush.horizontalGradient(colors = spectrumColors, startX = startX, endX = endX),
            topLeft = Offset(startX, centerY - barHeight / 2f),
            size = Size(endX - startX, barHeight),
            cornerRadius = corner,
        )
        drawRoundRect(
            color = borderColor,
            topLeft = Offset(startX, centerY - barHeight / 2f),
            size = Size(endX - startX, barHeight),
            cornerRadius = corner,
            style = Stroke(width = 1.dp.toPx()),
        )
        drawCircle(
            color = Color.Black.copy(alpha = 0.22f),
            radius = thumbRadius + 1.dp.toPx(),
            center = Offset(thumbX, centerY + 1.5.dp.toPx()),
        )
        drawCircle(
            color = selectedHueColor,
            radius = thumbRadius,
            center = Offset(thumbX, centerY),
        )
        drawCircle(
            color = Color.White,
            radius = thumbRadius,
            center = Offset(thumbX, centerY),
            style = Stroke(width = 2.5.dp.toPx()),
        )
    }
}

private fun hexToHsv(hex: String): FloatArray {
    val color = QuietReaderPalettes.parseHexColor(hex)
    val hsv = FloatArray(3)
    android.graphics.Color.colorToHSV(color.toArgb(), hsv)
    return hsv
}

private fun hsvToHex(
    hue: Float,
    saturation: Float,
    value: Float,
): String {
    val argb =
        android.graphics.Color.HSVToColor(
            floatArrayOf(
                hue.coerceIn(0f, MAX_HUE_DEGREES),
                saturation.coerceIn(0f, 1f),
                value.coerceIn(0f, 1f),
            ),
        )
    return String.format(Locale.US, "#%06X", argb and RGB_MASK)
}

private const val MAX_HUE_DEGREES = 360f
private const val MIN_HUE_PRESERVE_THRESHOLD = 0.01f
private const val RGB_MASK = 0xFFFFFF
