package com.libreglance.app.model

import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.TimeZone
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

enum class TrendArrow(
    val code: Int,
    val symbol: String,
    val labelDe: String,
    val watchLabelDe: String
) {
    FALLING_FAST(1, "↓↓", "Fällt schnell", "Fallend ↓↓"),
    FALLING(2, "↘", "Fällt", "Fallend ↘"),
    STABLE(3, "→", "Stabil", "Stabil →"),
    RISING(4, "↗", "Steigt", "Steigend ↗"),
    RISING_FAST(5, "↑↑", "Steigt schnell", "Steigend ↑↑"),
    UNKNOWN(0, "?", "Unbekannt", "");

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

data class LibreAccount(
    val id: String,
    val label: String = "",
    val email: String = "",
    val password: String = "",
    val region: String = "",
    val topLevelDomain: String = "io",
    val apiVersion: String = "4.17.0",
    val autoAcceptTou: Boolean = true
) {
    fun displayLabel(): String = label.trim().ifEmpty { email.trim().ifEmpty { "Konto" } }
}

data class PatientInfo(
    val id: String,
    val displayName: String,
    val accountId: String = ""
)

data class PatientSnapshot(
    val patient: PatientInfo,
    val latestReading: GlucoseReading? = null,
    val history: List<GlucosePoint> = emptyList(),
    val lastSyncMs: Long = 0L
) {
    fun classifyColorArgb(alarms: AlarmThresholds, nowMs: Long = System.currentTimeMillis()): Int {
        val reading = latestReading ?: return 0xFF94A3B8.toInt()
        if (reading.isStale(nowMs, staleMinutes = 10)) return 0xFF94A3B8.toInt()
        return when {
            reading.mgDl <= alarms.veryLowMgDl || reading.mgDl >= alarms.veryHighMgDl -> 0xFFEF4444.toInt()
            reading.mgDl <= alarms.lowMgDl || reading.mgDl >= alarms.highMgDl -> 0xFFF59E0B.toInt()
            else -> 0xFF22C55E.toInt()
        }
    }
}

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
    val lowAlarmEnabled: Boolean = true,
    val highAlarmEnabled: Boolean = true,
    val veryLowMgDl: Int = 55,
    val lowMgDl: Int = 70,
    val highMgDl: Int = 180,
    val veryHighMgDl: Int = 250,
    val staleMinutes: Int = 15,
    val fastTrendAlert: Boolean = false,
    val repeatMinutes: Int = 15,
    val watchForwardingEnabled: Boolean = true,
    val periodicWatchPushMinutes: Int = 0, // 0 = off; supports 5, 10, 15, 30 min automatic push to Watch
    val monitorAllPatients: Boolean = true,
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
    val accounts: List<LibreAccount> = emptyList(),
    val patientId: String = "",
    val patientName: String = "",
    val unit: GlucoseUnit = GlucoseUnit.MG_DL,
    val pollIntervalMinutes: Int = 1,
    val serviceEnabled: Boolean = false,
    val autoAcceptTou: Boolean = true,
    val demoMode: Boolean = false,
    val alarms: AlarmThresholds = AlarmThresholds()
) {
    fun effectiveAccounts(): List<LibreAccount> {
        val valid = accounts.filter { it.email.isNotBlank() && it.password.isNotBlank() }
        if (valid.isNotEmpty()) return valid
        if (email.isNotBlank() && password.isNotBlank()) {
            return listOf(
                LibreAccount(
                    id = PRIMARY_ACCOUNT_ID,
                    email = email,
                    password = password,
                    region = region,
                    topLevelDomain = topLevelDomain,
                    apiVersion = apiVersion,
                    autoAcceptTou = autoAcceptTou
                )
            )
        }
        return emptyList()
    }

    companion object {
        const val PRIMARY_ACCOUNT_ID = "primary"
    }
}

data class AppState(
    val config: AppConfig = AppConfig(),
    val latestReading: GlucoseReading? = null,
    val history: List<GlucosePoint> = emptyList(),
    val patients: List<PatientInfo> = emptyList(),
    val patientSnapshots: Map<String, PatientSnapshot> = emptyMap(),
    val connectionState: ConnectionState = ConnectionState.IDLE,
    val statusMessage: String = "Nicht verbunden",
    val snoozeUntilMs: Long = 0L,
    val lastSyncMs: Long = 0L
) {
    fun isSnoozed(nowMs: Long = System.currentTimeMillis()): Boolean = snoozeUntilMs > nowMs

    fun snapshotForPatient(patientId: String?): PatientSnapshot? {
        val targetId = patientId?.trim().orEmpty()
        if (targetId.isNotEmpty()) {
            patientSnapshots[targetId]?.let { return it }
            if (targetId == config.patientId) {
                val info = patients.firstOrNull { it.id == targetId }
                    ?: PatientInfo(targetId, config.patientName)
                return PatientSnapshot(info, latestReading, history, lastSyncMs)
            }
            val knownPatient = patients.firstOrNull { it.id == targetId }
            if (knownPatient != null) {
                return PatientSnapshot(knownPatient, null, emptyList(), 0L)
            }
            return null
        }

        if (config.patientId.isNotBlank()) {
            patientSnapshots[config.patientId]?.let { return it }
        }
        val fallbackName = config.patientName.ifBlank { patients.firstOrNull()?.displayName.orEmpty() }
        val fallbackId = config.patientId.ifBlank { patients.firstOrNull()?.id.orEmpty() }
        if (latestReading == null && fallbackName.isBlank()) return null
        return PatientSnapshot(
            patient = PatientInfo(fallbackId, fallbackName),
            latestReading = latestReading,
            history = history,
            lastSyncMs = lastSyncMs
        )
    }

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

object ChartTimeScale {
    const val WINDOW_24H_MS = 24L * 60L * 60L * 1000L
    const val GAP_BREAK_MS = 45L * 60L * 1000L

    /**
     * Returns clock-aligned 3-hour timestamps (00:00, 03:00, 06:00, ..., 21:00)
     * in the given timezone that fall within [startMs, endMs].
     */
    fun computeThreeHourTicks(
        startMs: Long,
        endMs: Long,
        timeZone: TimeZone = TimeZone.getDefault()
    ): List<Long> {
        if (endMs <= startMs) return emptyList()
        val cal = Calendar.getInstance(timeZone).apply {
            timeInMillis = startMs
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
            val alignedHour = (get(Calendar.HOUR_OF_DAY) / 3) * 3
            set(Calendar.HOUR_OF_DAY, alignedHour)
        }
        while (cal.timeInMillis < startMs) {
            cal.add(Calendar.HOUR_OF_DAY, 3)
        }
        val ticks = ArrayList<Long>(9)
        while (cal.timeInMillis <= endMs) {
            ticks.add(cal.timeInMillis)
            cal.add(Calendar.HOUR_OF_DAY, 3)
        }
        return ticks
    }

    fun formatTickHour(timestampMs: Long, timeZone: TimeZone = TimeZone.getDefault()): String {
        val fmt = SimpleDateFormat("HH:mm", Locale.GERMANY)
        fmt.timeZone = timeZone
        return fmt.format(Date(timestampMs))
    }
}

data class WatchNotificationContent(
    val title: String,
    val body: String
)

object WatchMessageFormatter {

    fun rangeStatusDe(mgDl: Int, thresholds: AlarmThresholds): String? {
        return when {
            mgDl <= thresholds.veryLowMgDl -> "SEHR NIEDRIG"
            mgDl <= thresholds.lowMgDl -> "NIEDRIG"
            mgDl >= thresholds.veryHighMgDl -> "SEHR HOCH"
            mgDl >= thresholds.highMgDl -> "HOCH"
            else -> null
        }
    }

    fun formatSnapshot(
        reading: GlucoseReading,
        unit: GlucoseUnit,
        thresholds: AlarmThresholds,
        personName: String? = null
    ): WatchNotificationContent {
        val rawValue = unit.formatValue(reading.mgDl)
        val watchNumber = thresholds.watchDisplayStyle.formatValue(rawValue)
        val rangeStatus = rangeStatusDe(reading.mgDl, thresholds)
        val trendText = reading.trend.watchLabelDe

        val titleSuffix = rangeStatus ?: trendText
        val baseTitle = if (titleSuffix.isNotEmpty()) "$watchNumber  $titleSuffix" else watchNumber

        val detailParts = buildList {
            if (rangeStatus != null) add(rangeStatus)
            if (trendText.isNotEmpty()) add(trendText)
        }
        val baseBody = if (detailParts.isNotEmpty()) {
            "$watchNumber  ${detailParts.joinToString(" · ")}"
        } else {
            watchNumber
        }

        val name = personName?.trim().orEmpty()
        return if (name.isNotEmpty()) {
            WatchNotificationContent(
                title = "$name · $baseTitle",
                body = "$name: $baseBody"
            )
        } else {
            WatchNotificationContent(title = baseTitle, body = baseBody)
        }
    }

    fun formatAlarm(
        alarmType: AlarmType,
        reading: GlucoseReading?,
        unit: GlucoseUnit,
        thresholds: AlarmThresholds,
        nowMs: Long = System.currentTimeMillis(),
        personName: String? = null
    ): WatchNotificationContent {
        val name = personName?.trim().orEmpty()
        if (alarmType == AlarmType.STALE) {
            val age = reading?.ageMinutes(nowMs) ?: thresholds.staleMinutes.toLong()
            return if (name.isNotEmpty()) {
                WatchNotificationContent(
                    title = "$name · KEIN WERT",
                    body = "$name: $age Min"
                )
            } else {
                WatchNotificationContent(
                    title = "KEIN WERT",
                    body = "$age Min"
                )
            }
        }

        val rawValue = reading?.let { unit.formatValue(it.mgDl) } ?: "---"
        val watchNumber = thresholds.watchDisplayStyle.formatValue(rawValue)
        val trendText = reading?.trend?.watchLabelDe.orEmpty()

        val baseTitle = "$watchNumber  ${alarmType.titleDe}"
        val baseBody = if (trendText.isNotEmpty()) {
            "$watchNumber  ${alarmType.titleDe} · $trendText"
        } else {
            baseTitle
        }
        return if (name.isNotEmpty()) {
            WatchNotificationContent(
                title = "$name · $baseTitle",
                body = "$name: $baseBody"
            )
        } else {
            WatchNotificationContent(title = baseTitle, body = baseBody)
        }
    }
}
