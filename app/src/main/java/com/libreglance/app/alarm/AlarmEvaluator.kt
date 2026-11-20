package com.libreglance.app.alarm

import com.libreglance.app.model.AlarmThresholds
import com.libreglance.app.model.AlarmType
import com.libreglance.app.model.GlucoseReading
import com.libreglance.app.model.TrendArrow

/**
 * Pure Kotlin alarm evaluation engine for FreeStyle Libre 3 readings.
 * Supports escalation (e.g. LOW -> VERY_LOW bypasses cooldown) and snooze.
 */
object AlarmEvaluator {

    data class AlarmDecision(
        val type: AlarmType,
        val shouldNotify: Boolean,
        val reason: String
    )

    fun classify(
        reading: GlucoseReading?,
        thresholds: AlarmThresholds,
        nowMs: Long = System.currentTimeMillis()
    ): AlarmType {
        if (!thresholds.enabled || reading == null) return AlarmType.NONE

        val ageMin = reading.ageMinutes(nowMs)
        if (thresholds.staleMinutes > 0 && ageMin >= thresholds.staleMinutes) {
            return AlarmType.STALE
        }

        return when {
            reading.mgDl <= thresholds.veryLowMgDl -> AlarmType.VERY_LOW
            reading.mgDl <= thresholds.lowMgDl -> AlarmType.LOW
            reading.mgDl >= thresholds.veryHighMgDl -> AlarmType.VERY_HIGH
            reading.mgDl >= thresholds.highMgDl -> AlarmType.HIGH
            thresholds.fastTrendAlert && reading.trend == TrendArrow.FALLING_FAST -> AlarmType.FALLING_FAST
            thresholds.fastTrendAlert && reading.trend == TrendArrow.RISING_FAST -> AlarmType.RISING_FAST
            else -> AlarmType.NONE
        }
    }

    fun evaluate(
        reading: GlucoseReading?,
        thresholds: AlarmThresholds,
        lastAlarmType: AlarmType,
        lastAlarmTimeMs: Long,
        snoozeUntilMs: Long,
        nowMs: Long = System.currentTimeMillis()
    ): AlarmDecision {
        val current = classify(reading, thresholds, nowMs)
        if (current == AlarmType.NONE) {
            return AlarmDecision(AlarmType.NONE, false, "Im Zielbereich")
        }

        // Respect user snooze, except urgent VERY_LOW always breaks through if snooze isn't explicitly for it
        if (snoozeUntilMs > nowMs && current != AlarmType.VERY_LOW) {
            return AlarmDecision(current, false, "Schlummermodus aktiv")
        }

        val repeatMs = thresholds.repeatMinutes.coerceAtLeast(1) * 60_000L
        val elapsedSinceLast = nowMs - lastAlarmTimeMs

        // Escalation (e.g. LOW -> VERY_LOW or HIGH -> VERY_HIGH) triggers immediately
        val isEscalation = current.severity > lastAlarmType.severity
        val isDifferentCategory = current != lastAlarmType && lastAlarmType != AlarmType.NONE
        val cooldownElapsed = lastAlarmTimeMs == 0L || elapsedSinceLast >= repeatMs

        val shouldTrigger = isEscalation || isDifferentCategory || cooldownElapsed
        val reason = when {
            isEscalation -> "Eskalation auf ${current.titleDe}"
            isDifferentCategory -> "Neuer Alarmtyp ${current.titleDe}"
            cooldownElapsed -> "Wiederholungsintervall erreicht"
            else -> "Abklingzeit aktiv"
        }
        return AlarmDecision(current, shouldTrigger, reason)
    }
}
