package com.radafiq

import android.os.SystemClock
import android.util.Log
import java.util.Locale

/** Measures completed operations. Logs only the fixed metric name and elapsed milliseconds. */
internal suspend fun recordSamples(metric: String, count: Int, operation: suspend () -> Unit) {
    val samples = mutableListOf<String>()
    repeat(count) {
        val start = SystemClock.elapsedRealtimeNanos()
        operation()
        samples += String.format(Locale.ROOT, "%.2f", (SystemClock.elapsedRealtimeNanos() - start) / 1_000_000.0)
    }
    Log.i("RadafiqQaTiming", "$metric ms=${samples.joinToString(",")}")
}
