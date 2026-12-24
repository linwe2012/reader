package com.linleon.reader.feature.reader

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.text.format.DateFormat
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import com.linleon.reader.model.FooterTimeFormat
import kotlinx.coroutines.delay
import java.time.LocalTime
import java.time.format.DateTimeFormatter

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
