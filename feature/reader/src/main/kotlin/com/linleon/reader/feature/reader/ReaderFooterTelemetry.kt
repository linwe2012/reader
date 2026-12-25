package com.linleon.reader.feature.reader

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.text.format.DateFormat
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.linleon.reader.model.FooterTimeFormat
import kotlinx.coroutines.delay
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import com.linleon.reader.core.ui.R as UiR

/** Observes current device battery percentage via `ACTION_BATTERY_CHANGED` without polling. */
@Composable
fun rememberBatteryPercent(enabled: Boolean): Int? {
    val context = LocalContext.current
    var batteryPct by remember(enabled) { mutableStateOf<Int?>(null) }

    DisposableEffect(context, enabled) {
        if (!enabled) {
            batteryPct = null
            onDispose { }
        } else {
            fun readIntent(intent: Intent?): Int? {
                if (intent == null) return null
                val level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
                val scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, -1)
                if (level < 0 || scale <= 0) return null
                return ((level * 100f) / scale.toFloat()).toInt().coerceIn(0, 100)
            }
            val filter = IntentFilter(Intent.ACTION_BATTERY_CHANGED)
            val receiver =
                object : BroadcastReceiver() {
                    override fun onReceive(
                        ctx: Context?,
                        intent: Intent?,
                    ) {
                        batteryPct = readIntent(intent)
                    }
                }
            val sticky = context.registerReceiver(receiver, filter)
            batteryPct = readIntent(sticky)
            onDispose {
                runCatching { context.unregisterReceiver(receiver) }
            }
        }
    }
    return batteryPct
}

/** Formats the current clock time using [format] and refreshes on the exact minute boundary. */
@Composable
fun rememberFormattedClock(format: FooterTimeFormat): String {
    val context = LocalContext.current
    var label by remember(format) { mutableStateOf("") }

    LaunchedEffect(context, format) {
        if (format == FooterTimeFormat.OFF) {
            label = ""
            return@LaunchedEffect
        }
        val is24Hour = DateFormat.is24HourFormat(context)
        val formatter =
            when (format) {
                FooterTimeFormat.HOUR ->
                    if (is24Hour) {
                        DateTimeFormatter.ofPattern("HH")
                    } else {
                        DateTimeFormatter.ofPattern("h a")
                    }
                FooterTimeFormat.HOUR_MINUTE ->
                    if (is24Hour) {
                        DateTimeFormatter.ofPattern("HH:mm")
                    } else {
                        DateTimeFormatter.ofPattern("h:mm")
                    }
                FooterTimeFormat.OFF -> return@LaunchedEffect
            }
        while (true) {
            val now = LocalTime.now()
            label = now.format(formatter)
            val sleepMs = ((60 - now.second).coerceAtLeast(1) * 1_000L)
            delay(sleepMs)
        }
    }
    return label
}

/** Crisp minimal horizontal battery glyph filled proportionally to [percent]. */
@Composable
fun BatteryLevelIcon(
    percent: Int,
    tint: Color,
    modifier: Modifier = Modifier,
) {
    val clamped = percent.coerceIn(0, 100)
    val effectiveTint = if (clamped <= LOW_BATTERY_THRESHOLD) LOW_BATTERY_COLOR else tint
    val batteryCd = stringResource(UiR.string.reader_battery_cd, clamped)
    Canvas(
        modifier =
            modifier
                .size(width = 20.dp, height = 10.dp)
                .semantics { contentDescription = batteryCd },
    ) {
        val strokePx = 1.1.dp.toPx()
        val nubWidth = 1.8.dp.toPx()
        val nubGap = 1.dp.toPx()
        val bodyWidth = (size.width - nubWidth - nubGap).coerceAtLeast(1f)
        val cornerPx = 2.dp.toPx()

        drawRoundRect(
            color = effectiveTint,
            topLeft = Offset(strokePx / 2f, strokePx / 2f),
            size = Size(bodyWidth - strokePx, size.height - strokePx),
            cornerRadius = CornerRadius(cornerPx, cornerPx),
            style = Stroke(width = strokePx),
        )

        val nubHeight = size.height * 0.44f
        drawRoundRect(
            color = effectiveTint,
            topLeft = Offset(bodyWidth + nubGap, (size.height - nubHeight) / 2f),
            size = Size(nubWidth, nubHeight),
            cornerRadius = CornerRadius(1.dp.toPx(), 1.dp.toPx()),
        )

        val inset = strokePx + 1.1.dp.toPx()
        val maxFillWidth = (bodyWidth - inset * 2f).coerceAtLeast(0f)
        val fillWidth = (maxFillWidth * (clamped / 100f)).coerceAtLeast(if (clamped > 0) 1.5.dp.toPx() else 0f)
        if (fillWidth > 0f) {
            drawRoundRect(
                color = effectiveTint,
                topLeft = Offset(inset, inset),
                size = Size(fillWidth, (size.height - inset * 2f).coerceAtLeast(0f)),
                cornerRadius = CornerRadius(1.dp.toPx(), 1.dp.toPx()),
            )
        }
    }
}

private const val LOW_BATTERY_THRESHOLD = 15
private val LOW_BATTERY_COLOR = Color(0xFFD9534F)
