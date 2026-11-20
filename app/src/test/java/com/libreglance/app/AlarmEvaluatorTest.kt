package com.libreglance.app

import com.libreglance.app.alarm.AlarmEvaluator
import com.libreglance.app.alarm.AlarmMediaPlayer
import com.libreglance.app.model.AlarmThresholds
import com.libreglance.app.model.AlarmType
import com.libreglance.app.model.GlucoseReading
import com.libreglance.app.model.GlucoseUnit
import com.libreglance.app.model.TrendArrow
import com.libreglance.app.model.WatchDisplayStyle
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AlarmEvaluatorTest {

    private val now = 1_730_000_000_000L
    private val thresholds = AlarmThresholds(
        enabled = true,
        veryLowMgDl = 55,
        lowMgDl = 70,
        highMgDl = 180,
        veryHighMgDl = 250,
        staleMinutes = 15,
        fastTrendAlert = true,
        repeatMinutes = 15
    )

    @Test
    fun classifiesRangesAndStaleCorrectly() {
        assertEquals(
            AlarmType.VERY_LOW,
            AlarmEvaluator.classify(GlucoseReading(54, now, TrendArrow.FALLING), thresholds, now)
        )
        assertEquals(
            AlarmType.LOW,
            AlarmEvaluator.classify(GlucoseReading(68, now, TrendArrow.STABLE), thresholds, now)
        )
        assertEquals(
            AlarmType.NONE,
            AlarmEvaluator.classify(GlucoseReading(112, now, TrendArrow.STABLE), thresholds, now)
        )
        assertEquals(
            AlarmType.HIGH,
            AlarmEvaluator.classify(GlucoseReading(195, now, TrendArrow.RISING), thresholds, now)
        )
        assertEquals(
            AlarmType.VERY_HIGH,
            AlarmEvaluator.classify(GlucoseReading(262, now, TrendArrow.RISING_FAST), thresholds, now)
        )
        assertEquals(
            AlarmType.FALLING_FAST,
            AlarmEvaluator.classify(GlucoseReading(120, now, TrendArrow.FALLING_FAST), thresholds, now)
        )
        assertEquals(
            AlarmType.STALE,
            AlarmEvaluator.classify(GlucoseReading(110, now - 16 * 60_000L, TrendArrow.STABLE), thresholds, now)
        )
    }

    @Test
    fun cooldownPreventsWatchSpamButEscalationTriggersImmediately() {
        val lowReading = GlucoseReading(65, now, TrendArrow.FALLING)
        // Same LOW alarm 5 min later -> suppressed by 15-min cooldown
        val suppressed = AlarmEvaluator.evaluate(
            reading = lowReading,
            thresholds = thresholds,
            lastAlarmType = AlarmType.LOW,
            lastAlarmTimeMs = now - 5 * 60_000L,
            snoozeUntilMs = 0L,
            nowMs = now
        )
        assertFalse(suppressed.shouldNotify)
        assertEquals(AlarmType.LOW, suppressed.type)

        // Escalation to VERY_LOW 5 min later -> MUST trigger immediately!
        val escalated = AlarmEvaluator.evaluate(
            reading = GlucoseReading(52, now, TrendArrow.FALLING_FAST),
            thresholds = thresholds,
            lastAlarmType = AlarmType.LOW,
            lastAlarmTimeMs = now - 5 * 60_000L,
            snoozeUntilMs = 0L,
            nowMs = now
        )
        assertTrue(escalated.shouldNotify)
        assertEquals(AlarmType.VERY_LOW, escalated.type)
    }

    @Test
    fun snoozeSuppressesHighAndLowButVeryLowBreaksThrough() {
        val snoozeUntil = now + 20 * 60_000L
        val highSnoozed = AlarmEvaluator.evaluate(
            reading = GlucoseReading(210, now, TrendArrow.RISING),
            thresholds = thresholds,
            lastAlarmType = AlarmType.NONE,
            lastAlarmTimeMs = 0L,
            snoozeUntilMs = snoozeUntil,
            nowMs = now
        )
        assertFalse(highSnoozed.shouldNotify)

        val urgentLow = AlarmEvaluator.evaluate(
            reading = GlucoseReading(51, now, TrendArrow.FALLING_FAST),
            thresholds = thresholds,
            lastAlarmType = AlarmType.NONE,
            lastAlarmTimeMs = 0L,
            snoozeUntilMs = snoozeUntil,
            nowMs = now
        )
        assertTrue(urgentLow.shouldNotify)
        assertEquals(AlarmType.VERY_LOW, urgentLow.type)
    }

    @Test
    fun formatsUnitsAndDeltasCorrectly() {
        assertEquals("118", GlucoseUnit.MG_DL.formatValue(118))
        assertEquals("6.5", GlucoseUnit.MMOL_L.formatValue(118))
        assertEquals("+5", GlucoseUnit.MG_DL.formatDelta(5))
        assertEquals("-4", GlucoseUnit.MG_DL.formatDelta(-4))
        assertEquals("+0.3", GlucoseUnit.MMOL_L.formatDelta(5))
    }

    @Test
    fun formatsSeniorWatchDisplayStylesCorrectly() {
        assertEquals("118", WatchDisplayStyle.PLAIN.formatValue("118"))
        assertEquals("１１８", WatchDisplayStyle.WIDE.formatValue("118"))
        assertEquals("1\uFE0F\u20E31\uFE0F\u20E38\uFE0F\u20E3", WatchDisplayStyle.EMOJI_TILES.formatValue("118"))
    }

    @Test
    fun defaultAlarmMediaDurationsMatchLowAndHighRules() {
        val defaults = AlarmThresholds()
        // Low: 10s vibration + 5s sound
        assertEquals(10 to 5, AlarmMediaPlayer.durationsFor(AlarmType.LOW, defaults))
        assertEquals(10 to 5, AlarmMediaPlayer.durationsFor(AlarmType.VERY_LOW, defaults))
        // High: 10s vibration + 0s (no sound), phone alarm disabled by default
        assertEquals(10 to 0, AlarmMediaPlayer.durationsFor(AlarmType.HIGH, defaults))
        assertEquals(10 to 0, AlarmMediaPlayer.durationsFor(AlarmType.VERY_HIGH, defaults))
        assertFalse(defaults.phoneAlarmEnabled)
        assertEquals(4, AlarmMediaPlayer.watchPulseCountFor(10))
        assertEquals(1, AlarmMediaPlayer.watchPulseCountFor(2))
    }
}
