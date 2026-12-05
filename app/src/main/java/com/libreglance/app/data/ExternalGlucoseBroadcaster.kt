package com.libreglance.app.data

import android.content.Context
import android.content.Intent
import com.libreglance.app.model.GlucoseReading
import com.libreglance.app.model.TrendArrow

/**
 * Lightweight optional local Android broadcast bridge for xDrip+, GlucoDataHandler,
 * AndroidAPS, Tasker, and third-party watchfaces using the de-facto standard
 * `com.eveningoutpost.dexdrip.BgEstimate` intent schema.
 */
object ExternalGlucoseBroadcaster {
    const val ACTION_XDrip_BG_ESTIMATE = "com.eveningoutpost.dexdrip.BgEstimate"

    const val EXTRA_BG_ESTIMATE = "com.eveningoutpost.dexdrip.Extras.BgEstimate"
    const val EXTRA_BG_SLOPE = "com.eveningoutpost.dexdrip.Extras.BgSlope"
    const val EXTRA_BG_SLOPE_NAME = "com.eveningoutpost.dexdrip.Extras.BgSlopeName"
    const val EXTRA_TIME = "com.eveningoutpost.dexdrip.Extras.Time"
    const val EXTRA_RAW = "com.eveningoutpost.dexdrip.Extras.Raw"
    const val EXTRA_SOURCE_INFO = "com.eveningoutpost.dexdrip.Extras.SourceInfo"

    fun slopeNameFor(trend: TrendArrow): String = when (trend) {
        TrendArrow.RISING_FAST -> "DoubleUp"
        TrendArrow.RISING -> "FortyFiveUp"
        TrendArrow.STABLE -> "Flat"
        TrendArrow.FALLING -> "FortyFiveDown"
        TrendArrow.FALLING_FAST -> "DoubleDown"
        TrendArrow.UNKNOWN -> "NONE"
    }

    /**
     * Approximate rate of change in mg/dL per minute for downstream consumers
     * (xDrip expects slope in mg/dL per ms, i.e., perMinute / 60_000.0).
     */
    fun slopePerMinuteFor(reading: GlucoseReading): Double {
        val d = reading.deltaMgDl
        if (d != null) {
            return (d / 5.0).coerceIn(-6.0, 6.0)
        }
        return when (reading.trend) {
            TrendArrow.RISING_FAST -> 2.5
            TrendArrow.RISING -> 1.2
            TrendArrow.STABLE -> 0.0
            TrendArrow.FALLING -> -1.2
            TrendArrow.FALLING_FAST -> -2.5
            TrendArrow.UNKNOWN -> 0.0
        }
    }

    fun broadcastReading(
        context: Context,
        reading: GlucoseReading,
        patientName: String = ""
    ) {
        val slopePerMin = slopePerMinuteFor(reading)
        val slopePerMs = slopePerMin / 60_000.0
        val sourceLabel = if (patientName.isNotBlank()) {
            "LibreGlance ($patientName)"
        } else {
            "LibreGlance"
        }

        val intent = Intent(ACTION_XDrip_BG_ESTIMATE).apply {
            addFlags(Intent.FLAG_INCLUDE_STOPPED_PACKAGES)
            putExtra(EXTRA_BG_ESTIMATE, reading.mgDl.toDouble())
            putExtra(EXTRA_BG_SLOPE, slopePerMs)
            putExtra(EXTRA_BG_SLOPE_NAME, slopeNameFor(reading.trend))
            putExtra(EXTRA_TIME, reading.timestampMs)
            putExtra(EXTRA_RAW, reading.mgDl.toDouble())
            putExtra(EXTRA_SOURCE_INFO, sourceLabel)
            // Generic convenience aliases read by some Tasker / GlucoDataHandler setups
            putExtra("glucose", reading.mgDl)
            putExtra("timestamp", reading.timestampMs)
            putExtra("patientName", patientName)
        }
        context.sendBroadcast(intent)
    }
}
