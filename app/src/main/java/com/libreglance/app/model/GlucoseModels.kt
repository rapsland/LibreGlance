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

enum class ProfilePreset(
    val labelDe: String,
    val veryLowMgDl: Int,
    val lowMgDl: Int,
    val highMgDl: Int,
    val veryHighMgDl: Int,
    val targetTirPercent: Int,
    val targetGmiPercent: Double
) {
    STANDARD("Standard (70–180)", 55, 70, 180, 250, 70, 7.0),
    SENIOR("Senioren / Schonend (80–200)", 65, 80, 200, 260, 50, 7.5),
    TIGHT("Streng / Sport (70–140)", 60, 70, 140, 180, 80, 6.0),
    PREGNANCY("Schwangerschaft (63–140)", 54, 63, 140, 180, 70, 6.0),
    CUSTOM("Individuell", 55, 70, 180, 250, 70, 7.0);
}

data class PersonProfile(
    val id: String,
    val displayName: String,
    val preset: ProfilePreset = ProfilePreset.STANDARD,
    val veryLowMgDl: Int = 55,
    val lowMgDl: Int = 70,
    val highMgDl: Int = 180,
    val veryHighMgDl: Int = 250,
    val targetTirPercent: Int = 70,
    val targetGmiPercent: Double = 7.0,
    val therapyNotes: String = "",
    val isCustomCreated: Boolean = false
) {
    fun toAnalysisThresholds(base: AlarmThresholds = AlarmThresholds()): AlarmThresholds {
        return base.copy(
            veryLowMgDl = veryLowMgDl,
            lowMgDl = lowMgDl,
            highMgDl = highMgDl,
            veryHighMgDl = veryHighMgDl
        )
    }

    companion object {
        fun fromPreset(
            id: String,
            displayName: String,
            preset: ProfilePreset,
            therapyNotes: String = "",
            isCustomCreated: Boolean = false
        ): PersonProfile = PersonProfile(
            id = id,
            displayName = displayName,
            preset = preset,
            veryLowMgDl = preset.veryLowMgDl,
            lowMgDl = preset.lowMgDl,
            highMgDl = preset.highMgDl,
            veryHighMgDl = preset.veryHighMgDl,
            targetTirPercent = preset.targetTirPercent,
            targetGmiPercent = preset.targetGmiPercent,
            therapyNotes = therapyNotes,
            isCustomCreated = isCustomCreated
        )
    }
}

enum class CareEventCategory(val labelDe: String) {
    MEAL("Mahlzeit / Snack"),
    DRINK("Getränk"),
    INSULIN("Insulin"),
    ACTIVITY("Aktivität"),
    SLEEP("Schlaf")
}

enum class CareEventTemplate(
    val category: CareEventCategory,
    val labelDe: String,
    val emoji: String,
    val unitHintDe: String
) {
    BREAKFAST(CareEventCategory.MEAL, "Frühstück", "🍳", "g KH (optional)"),
    LUNCH(CareEventCategory.MEAL, "Mittagessen", "🍽️", "g KH (optional)"),
    DINNER(CareEventCategory.MEAL, "Abendessen", "🥘", "g KH (optional)"),
    SNACK(CareEventCategory.MEAL, "Snack", "🍎", "g KH (optional)"),
    WATER(CareEventCategory.DRINK, "Wasser", "💧", "ml (optional)"),
    COFFEE(CareEventCategory.DRINK, "Kaffee", "☕", "ml (optional)"),
    TEA(CareEventCategory.DRINK, "Tee", "🍵", "ml (optional)"),
    BOLUS_INSULIN(CareEventCategory.INSULIN, "Bolus-Insulin", "💉", "IE (optional)"),
    BASAL_INSULIN(CareEventCategory.INSULIN, "Basal-Insulin", "🩺", "IE (optional)"),
    WALK(CareEventCategory.ACTIVITY, "Spaziergang", "🚶", "Dauer in Min"),
    WORKOUT(CareEventCategory.ACTIVITY, "Training / Sport", "🏃", "Dauer in Min"),
    CYCLING(CareEventCategory.ACTIVITY, "Radfahren", "🚴", "Dauer in Min"),
    DAILY_STEPS(CareEventCategory.ACTIVITY, "Schritte", "👟", "Schritte"),
    SLEEP(CareEventCategory.SLEEP, "Schlafzyklus", "😴", "Dauer in Min");
}

data class CareEvent(
    val id: String,
    val timestampMs: Long,
    val endTimestampMs: Long = timestampMs,
    val patientId: String,
    val patientName: String,
    val template: CareEventTemplate,
    val amountValue: Int = 0,
    val note: String = "",
    val source: String = "Manuell"
) {
    fun durationMinutes(): Long = ((endTimestampMs - timestampMs) / 60_000L).coerceAtLeast(0L)

    fun formattedSummaryDe(): String {
        val parts = ArrayList<String>(3)
        parts.add("${template.emoji} ${template.labelDe}")
        if (amountValue > 0) {
            val unitStr = when (template) {
                CareEventTemplate.DAILY_STEPS -> "$amountValue Schritte"
                else -> when (template.category) {
                    CareEventCategory.MEAL -> "${amountValue}g KH"
                    CareEventCategory.DRINK -> "${amountValue} ml"
                    CareEventCategory.INSULIN -> "${amountValue} IE"
                    CareEventCategory.ACTIVITY, CareEventCategory.SLEEP -> "${amountValue} Min"
                }
            }
            parts.add(unitStr)
        }
        if (note.isNotBlank()) parts.add(note)
        return parts.joinToString(" · ")
    }
}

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
    val externalBroadcastEnabled: Boolean = false,
    val periodicWatchPushMinutes: Int = 0, // 0 = off; supports 5, 10, 15, 30 min automatic push to Watch
    val monitorAllPatients: Boolean = true,
    val nightModeEnabled: Boolean = false,
    val nightModeStartHour: Int = 22,
    val nightModeEndHour: Int = 6,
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
    val chartRangeHours: Int = 24,
    val widgetChartRangeHours: Int = 24,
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
    val profiles: Map<String, PersonProfile> = emptyMap(),
    val eventRevision: Int = 0,
    val connectionState: ConnectionState = ConnectionState.IDLE,
    val statusMessage: String = "Nicht verbunden",
    val snoozeUntilMs: Long = 0L,
    val lastSyncMs: Long = 0L
) {
    fun isSnoozed(nowMs: Long = System.currentTimeMillis()): Boolean = snoozeUntilMs > nowMs

    fun profileForPatient(patientId: String?): PersonProfile {
        val targetId = patientId?.trim().orEmpty().ifEmpty { config.patientId }
        if (targetId.isNotEmpty()) {
            profiles[targetId]?.let { return it }
            val knownName = patients.firstOrNull { it.id == targetId }?.displayName
                ?: config.patientName.ifBlank { "Standard-Profil" }
            return PersonProfile(
                id = targetId,
                displayName = knownName,
                veryLowMgDl = config.alarms.veryLowMgDl,
                lowMgDl = config.alarms.lowMgDl,
                highMgDl = config.alarms.highMgDl,
                veryHighMgDl = config.alarms.veryHighMgDl
            )
        }
        return PersonProfile(
            id = "default",
            displayName = config.patientName.ifBlank { "Standard-Profil" },
            veryLowMgDl = config.alarms.veryLowMgDl,
            lowMgDl = config.alarms.lowMgDl,
            highMgDl = config.alarms.highMgDl,
            veryHighMgDl = config.alarms.veryHighMgDl
        )
    }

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
    const val Y_AXIS_MIN_MG_DL = 50f
    const val Y_AXIS_MAX_MG_DL = 250f
    const val WIDGET_Y_AXIS_MIN_MG_DL = 50f
    const val WIDGET_Y_AXIS_MAX_MG_DL = 200f
    const val WIDGET_REFERENCE_LINE_MG_DL = 100f
    val SUPPORTED_RANGE_HOURS = listOf(24, 12, 6, 3, 1)
    val WIDGET_RANGE_HOURS = listOf(24, 12, 6, 3, 2, 1)
    val Y_AXIS_TICKS_MG_DL = listOf(50, 80, 180, 250)
    val WIDGET_Y_AXIS_TICKS_MG_DL = listOf(50, 100, 150, 200)

    fun normalizeRangeHours(hours: Int): Int {
        return if (hours in SUPPORTED_RANGE_HOURS) hours else 24
    }

    fun normalizeWidgetRangeHours(hours: Int): Int {
        return if (hours in WIDGET_RANGE_HOURS) hours else 24
    }

    /**
     * Returns clock-aligned timestamps inside [startMs, endMs] using a step
     * matched to the selected chart range:
     *  - 24h -> every 3h
     *  - 12h -> every 2h
     *  -  6h -> every 1h
     *  -  3h -> every 30 min
     *  -  2h -> every 30 min
     *  -  1h -> every 15 min
     */
    fun computeTicksForRangeHours(
        startMs: Long,
        endMs: Long,
        rangeHours: Int,
        timeZone: TimeZone = TimeZone.getDefault()
    ): List<Long> {
        if (endMs <= startMs) return emptyList()
        val stepMinutes = when (normalizeWidgetRangeHours(rangeHours)) {
            1 -> 15
            2, 3 -> 30
            6 -> 60
            12 -> 120
            else -> 180
        }
        val cal = Calendar.getInstance(timeZone).apply {
            timeInMillis = startMs
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
            val totalMinutesOfDay = get(Calendar.HOUR_OF_DAY) * 60 + get(Calendar.MINUTE)
            val alignedMinutes = (totalMinutesOfDay / stepMinutes) * stepMinutes
            set(Calendar.HOUR_OF_DAY, alignedMinutes / 60)
            set(Calendar.MINUTE, alignedMinutes % 60)
        }
        while (cal.timeInMillis < startMs) {
            cal.add(Calendar.MINUTE, stepMinutes)
        }
        val ticks = ArrayList<Long>(10)
        while (cal.timeInMillis <= endMs) {
            ticks.add(cal.timeInMillis)
            cal.add(Calendar.MINUTE, stepMinutes)
        }
        return ticks
    }

    /**
     * Returns clock-aligned 3-hour timestamps (00:00, 03:00, 06:00, ..., 21:00)
     * in the given timezone that fall within [startMs, endMs].
     */
    fun computeThreeHourTicks(
        startMs: Long,
        endMs: Long,
        timeZone: TimeZone = TimeZone.getDefault()
    ): List<Long> = computeTicksForRangeHours(startMs, endMs, 24, timeZone)

    fun formatTickHour(timestampMs: Long, timeZone: TimeZone = TimeZone.getDefault()): String {
        val fmt = SimpleDateFormat("HH:mm", Locale.GERMANY)
        fmt.timeZone = timeZone
        return fmt.format(Date(timestampMs))
    }

    /**
     * Auto-scales Y-axis bounds to +/- 20 mg/dL around the plotted curve.
     */
    fun computeAutoYBounds(
        points: List<GlucosePoint>,
        paddingMgDl: Float = 20f
    ): Pair<Float, Float> {
        if (points.isEmpty()) return Y_AXIS_MIN_MG_DL to Y_AXIS_MAX_MG_DL
        val rawMin = points.minOf { it.mgDl }.toFloat() - paddingMgDl
        val rawMax = points.maxOf { it.mgDl }.toFloat() + paddingMgDl
        val minVal = rawMin.coerceAtLeast(30f)
        val maxVal = rawMax.coerceAtLeast(minVal + 20f)
        return minVal to maxVal
    }

    /**
     * Generates clean rounded Y-axis tick labels inside [minMgDl, maxMgDl].
     */
    fun computeAutoYTicks(minMgDl: Float, maxMgDl: Float): List<Int> {
        val span = (maxMgDl - minMgDl).coerceAtLeast(20f)
        val step = when {
            span <= 65f -> 10
            span <= 115f -> 20
            span <= 165f -> 25
            else -> 50
        }
        val firstTick = kotlin.math.ceil((minMgDl / step).toDouble()).toInt() * step
        val ticks = ArrayList<Int>(6)
        var t = firstTick
        while (t <= maxMgDl.toInt()) {
            ticks.add(t)
            t += step
        }
        if (ticks.size < 2) {
            ticks.clear()
            ticks.add(minMgDl.roundToInt())
            ticks.add(((minMgDl + maxMgDl) / 2f).roundToInt())
            ticks.add(maxMgDl.roundToInt())
        }
        return ticks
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
