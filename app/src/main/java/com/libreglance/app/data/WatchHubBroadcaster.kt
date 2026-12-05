package com.libreglance.app.data

import android.content.Context
import android.content.Intent
import com.libreglance.app.model.AppState
import com.libreglance.app.model.GlucosePoint
import com.libreglance.app.model.TrendArrow
import kotlin.math.roundToInt

/**
 * Direct structured telemetry broadcast to the BeyondGlance Watch companion app
 * (`de.rapsland.huaweiwatch`) for display on the Huawei Watch GT 2 Pro.
 */
object WatchHubBroadcaster {
    const val WATCH_HUB_PACKAGE = "de.rapsland.huaweiwatch"
    const val ACTION_LIBRE_UPDATE = "de.rapsland.huaweiwatch.ACTION_LIBRE_UPDATE"

    private const val THREE_HOURS_MS = 3L * 60L * 60_000L
    private const val BUCKET_COUNT = 10

    fun broadcastState(context: Context, state: AppState) {
        val snap = state.snapshotForPatient(state.config.patientId)
        val reading = snap?.latestReading ?: state.latestReading ?: return
        val history = snap?.history ?: state.history
        val patientName = snap?.patient?.displayName?.ifBlank { null }
            ?: state.config.patientName
        val profile = state.profileForPatient(snap?.patient?.id ?: state.config.patientId)
        val barsCsv = buildThreeHourBarsCsv(history, reading.timestampMs)

        val intent = Intent(ACTION_LIBRE_UPDATE).apply {
            setPackage(WATCH_HUB_PACKAGE)
            addFlags(Intent.FLAG_INCLUDE_STOPPED_PACKAGES)
            putExtra("mgDl", reading.mgDl)
            putExtra("trendCode", reading.trend.code)
            putExtra("trendSymbol", asciiTrendOrArrow(reading.trend))
            putExtra("deltaMgDl", reading.deltaMgDl ?: Int.MIN_VALUE)
            putExtra("timestampMs", reading.timestampMs)
            putExtra("patientName", patientName)
            putExtra("lowMgDl", profile.lowMgDl)
            putExtra("highMgDl", profile.highMgDl)
            putExtra("veryLowMgDl", profile.veryLowMgDl)
            putExtra("veryHighMgDl", profile.veryHighMgDl)
            putExtra("barsCsv", barsCsv)
        }
        runCatching { context.sendBroadcast(intent) }
    }

    internal fun buildThreeHourBarsCsv(
        history: List<GlucosePoint>,
        anchorMs: Long = System.currentTimeMillis()
    ): String {
        if (history.isEmpty()) return ""
        val endMs = maxOf(anchorMs, history.maxOf { it.timestampMs })
        val startMs = endMs - THREE_HOURS_MS
        val bucketMs = THREE_HOURS_MS / BUCKET_COUNT
        val buckets = IntArray(BUCKET_COUNT)

        for (i in 0 until BUCKET_COUNT) {
            val bStart = startMs + i * bucketMs
            val bEnd = if (i == BUCKET_COUNT - 1) endMs + 1L else bStart + bucketMs
            val pts = history.filter { it.timestampMs in bStart until bEnd }
            if (pts.isNotEmpty()) {
                buckets[i] = pts.map { it.mgDl }.average().roundToInt()
            }
        }
        return buckets.joinToString(",")
    }

    private fun asciiTrendOrArrow(trend: TrendArrow): String = when (trend) {
        TrendArrow.FALLING_FAST -> "↓↓"
        TrendArrow.FALLING -> "↘"
        TrendArrow.STABLE -> "→"
        TrendArrow.RISING -> "↗"
        TrendArrow.RISING_FAST -> "↑↑"
        TrendArrow.UNKNOWN -> "?"
    }
}
