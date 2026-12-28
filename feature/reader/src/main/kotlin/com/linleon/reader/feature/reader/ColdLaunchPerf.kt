package com.linleon.reader.feature.reader

import android.os.SystemClock
import android.util.Log

/**
 * Lightweight cold-launch stage profiler anchored to Activity creation.
 * Logs `ColdLaunchPerf` markers to logcat for ADB profiling on physical devices.
 */
object ColdLaunchPerf {
    private const val TAG = "ColdLaunchPerf"

    @Volatile
    private var anchorElapsedMs: Long = 0L

    fun markLaunchStart(detail: String = "") {
        anchorElapsedMs = SystemClock.elapsedRealtime()
        Log.i(TAG, "t=+0ms stage=launch_start $detail".trim())
    }

    fun mark(
        stage: String,
        detail: String = "",
    ) {
        val anchor = anchorElapsedMs
        val dt = if (anchor > 0L) SystemClock.elapsedRealtime() - anchor else -1L
        val msg =
            if (detail.isEmpty()) {
                "t=+${dt}ms stage=$stage"
            } else {
                "t=+${dt}ms stage=$stage $detail"
            }
        Log.i(TAG, msg)
    }

    fun nowMs(): Long = SystemClock.elapsedRealtime()
}
