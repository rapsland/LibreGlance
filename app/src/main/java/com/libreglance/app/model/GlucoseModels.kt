package com.libreglance.app.model

import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

enum class GlucoseUnit(val label: String) {
    MG_DL("mg/dL"),
    MMOL_L("mmol/L");

    fun formatValue(mgDl: Int): String {
        return when (this) {
            MG_DL -> mgDl.toString()
            MMOL_L -> String.format(Locale.US, "%.1f", mgDl / 18.0182)
        }
    }

    fun formatDelta(deltaMgDl: Int?): String {
        if (deltaMgDl == null) return "--"
        return when (this) {
            MG_DL -> if (deltaMgDl >= 0) "+$deltaMgDl" else "$deltaMgDl"
            MMOL_L -> {
                val mmol = deltaMgDl / 18.0182
                if (mmol >= 0.0) String.format(Locale.US, "+%.1f", mmol)
                else String.format(Locale.US, "%.1f", mmol)
            }
        }
    }
}

enum class TrendArrow(val code: Int, val symbol: String, val labelDe: String) {
    FALLING_FAST(1, "↓↓", "Fällt schnell"),
    FALLING(2, "↘", "Fällt"),
    STABLE(3, "→", "Stabil"),
    RISING(4, "↗", "Steigt"),
    RISING_FAST(5, "↑↑", "Steigt schnell"),
    UNKNOWN(0, "?", "Unbekannt");

    companion object {
        fun fromCode(code: Int?): TrendArrow = entries.firstOrNull { it.code == code } ?: UNKNOWN
    }
}

data class GlucosePoint(
    val timestampMs: Long,
    val mgDl: Int
)

data class GlucoseReading(
    val mgDl: Int,
    val timestampMs: Long,
    val trend: TrendArrow,
    val deltaMgDl: Int? = null,
    val sensorSerial: String = "",
    val sensorStartEpochSec: Long = 0L,
    val isHighFlag: Boolean = false,
    val isLowFlag: Boolean = false,
    val receivedAtMs: Long = System.currentTimeMillis()
) {
    fun ageMinutes(nowMs: Long = System.currentTimeMillis()): Long {
        val diff = nowMs - timestampMs
        return if (diff <= 0L) 0L else diff / 60_000L
    }

    fun isStale(nowMs: Long = System.currentTimeMillis(), staleMinutes: Int = 6): Boolean {
        return ageMinutes(nowMs) >= staleMinutes
    }

    fun formattedAgeDe(nowMs: Long = System.currentTimeMillis()): String {
        val min = ageMinutes(nowMs)
        return when {
            min <= 0L -> "Gerade eben"
            min == 1L -> "vor 1 Min"
            min < 60L -> "vor $min Min"
            else -> "vor ${min / 60} Std"
        }
    }
}

data class PatientInfo(
    val id: String,
    val displayName: String
)

enum class AlarmType(
    val severity: Int,
    val titleDe: String,
    val watchPrefix: String
) {
    NONE(0, "OK", ""),
    VERY_LOW(4, "SEHR NIEDRIG", "🚨 SEHR NIEDRIG"),
    LOW(3, "NIEDRIG", "⚠️ NIEDRIG"),
    HIGH(2, "HOCH", "⚠️ HOCH"),
    VERY_HIGH(3, "SEHR HOCH", "🚨 SEHR HOCH"),
    FALLING_FAST(2, "FÄLLT SCHNELL", "⬇️ FÄLLT SCHNELL"),
    RISING_FAST(1, "STEIGT SCHNELL", "⬆️ STEIGT SCHNELL"),
    STALE(2, "KEINE NEUEN WERTE", "📡 SIGNALVERLUST");
}

enum class WatchDisplayStyle(val labelDe: String) {
    EMOJI_TILES("Kacheln 1️⃣2️⃣8️⃣"),
    WIDE("Breit １２８"),
    PLAIN("Standard 128");

    fun formatValue(rawNumber: String): String {
        return when (this) {
            PLAIN -> rawNumber
            WIDE -> buildString {
                for (ch in rawNumber) {
                    when (ch) {
                        in '0'..'9' -> append((0xFF10 + (ch - '0')).toChar())
                        '.' -> append('．')
                        ',' -> append('，')
                        else -> append(ch)
                    }
                }
            }
            EMOJI_TILES -> buildString {
                for (ch in rawNumber) {
                    when (ch) {
                        in '0'..'9' -> {
                            append(ch)
                            append('\uFE0F')
                            append('\u20E3')
                        }
                        '.', ',' -> append("·")
                        else -> append(ch)
                    }
                }
            }
        }
    }
}

data class AlarmThresholds(
    val enabled: Boolean = true,
    val veryLowMgDl: Int = 55,
    val lowMgDl: Int = 70,
    val highMgDl: Int = 180,
    val veryHighMgDl: Int = 250,
    val staleMinutes: Int = 15,
    val fastTrendAlert: Boolean = false,
    val repeatMinutes: Int = 15,
    val watchForwardingEnabled: Boolean = true,
    val periodicWatchPushMinutes: Int = 0, // 0 = off (only alarms go to Redmi Watch 5)
    val watchDisplayStyle: WatchDisplayStyle = WatchDisplayStyle.EMOJI_TILES,
    val lowVibrateSeconds: Int = 10,
    val lowSoundSeconds: Int = 5,
    val highVibrateSeconds: Int = 10,
    val highSoundSeconds: Int = 0,
    val phoneAlarmEnabled: Boolean = false
)

enum class ConnectionState {
    IDLE,
    CONNECTING,
    CONNECTED,
    DEMO,
    NO_INTERNET,
    ERROR
}

data class AppConfig(
    val email: String = "",
    val password: String = "",
    val region: String = "",
    val topLevelDomain: String = "io",
    val apiVersion: String = "4.17.0",
    val patientId: String = "",
    val patientName: String = "",
    val unit: GlucoseUnit = GlucoseUnit.MG_DL,
    val pollIntervalMinutes: Int = 1,
    val serviceEnabled: Boolean = false,
    val autoAcceptTou: Boolean = true,
    val demoMode: Boolean = false,
    val alarms: AlarmThresholds = AlarmThresholds()
)

data class AppState(
    val config: AppConfig = AppConfig(),
    val latestReading: GlucoseReading? = null,
    val history: List<GlucosePoint> = emptyList(),
    val patients: List<PatientInfo> = emptyList(),
    val connectionState: ConnectionState = ConnectionState.IDLE,
    val statusMessage: String = "Nicht verbunden",
    val snoozeUntilMs: Long = 0L,
    val lastSyncMs: Long = 0L
) {
    fun isSnoozed(nowMs: Long = System.currentTimeMillis()): Boolean = snoozeUntilMs > nowMs

    fun classifyColorArgb(nowMs: Long = System.currentTimeMillis()): Int {
        val reading = latestReading ?: return 0xFF94A3B8.toInt()
        if (reading.isStale(nowMs, staleMinutes = 10)) return 0xFF94A3B8.toInt()
        val a = config.alarms
        return when {
            reading.mgDl <= a.veryLowMgDl || reading.mgDl >= a.veryHighMgDl -> 0xFFEF4444.toInt()
            reading.mgDl <= a.lowMgDl || reading.mgDl >= a.highMgDl -> 0xFFF59E0B.toInt()
            else -> 0xFF22C55E.toInt()
        }
    }
}

object GlucoseMath {
    fun isValidMgDl(value: Int): Boolean = value in 20..600

    fun computeDeltaMgDl(current: GlucoseReading, history: List<GlucosePoint>): Int? {
        // Find a reading 1 to 10 minutes earlier, preferring closest to 5 min or 1 min
        val targetMinMs = current.timestampMs - 10 * 60_000L
        val targetMaxMs = current.timestampMs - 45_000L
        val candidates = history.filter { it.timestampMs in targetMinMs..targetMaxMs }
        if (candidates.isEmpty()) return null
        val ref = candidates.minByOrNull { abs((current.timestampMs - it.timestampMs) - 60_000L) }
            ?: candidates.last()
        return current.mgDl - ref.mgDl
    }

    fun mgDlToMmol(mgDl: Int): Double = (mgDl / 18.0182 * 10.0).roundToInt() / 10.0
}
