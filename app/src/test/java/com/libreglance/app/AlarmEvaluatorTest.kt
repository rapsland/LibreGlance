package com.libreglance.app

import com.libreglance.app.alarm.AlarmEvaluator
import com.libreglance.app.alarm.AlarmMediaPlayer
import com.libreglance.app.model.AlarmThresholds
import com.libreglance.app.model.AlarmType
import com.libreglance.app.model.AppConfig
import com.libreglance.app.model.AppState
import com.libreglance.app.model.ChartTimeScale
import com.libreglance.app.model.GlucoseReading
import com.libreglance.app.model.GlucoseUnit
import com.libreglance.app.model.LibreAccount
import com.libreglance.app.model.PatientInfo
import com.libreglance.app.model.PatientSnapshot
import com.libreglance.app.model.TrendArrow
import com.libreglance.app.model.WatchDisplayStyle
import com.libreglance.app.model.WatchMessageFormatter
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

    @Test
    fun lowAndHighAlarmsCanBeToggledIndependently() {
        val lowReading = GlucoseReading(65, now, TrendArrow.FALLING)
        val veryLowReading = GlucoseReading(50, now, TrendArrow.FALLING_FAST)
        val highReading = GlucoseReading(210, now, TrendArrow.RISING)
        val veryHighReading = GlucoseReading(270, now, TrendArrow.RISING_FAST)

        val onlyLow = thresholds.copy(lowAlarmEnabled = true, highAlarmEnabled = false)
        assertEquals(AlarmType.LOW, AlarmEvaluator.classify(lowReading, onlyLow, now))
        assertEquals(AlarmType.VERY_LOW, AlarmEvaluator.classify(veryLowReading, onlyLow, now))
        assertEquals(AlarmType.NONE, AlarmEvaluator.classify(highReading, onlyLow, now))
        assertEquals(AlarmType.RISING_FAST, AlarmEvaluator.classify(veryHighReading, onlyLow, now))

        val onlyHigh = thresholds.copy(lowAlarmEnabled = false, highAlarmEnabled = true)
        assertEquals(AlarmType.NONE, AlarmEvaluator.classify(lowReading, onlyHigh, now))
        assertEquals(AlarmType.FALLING_FAST, AlarmEvaluator.classify(veryLowReading, onlyHigh, now))
        assertEquals(AlarmType.HIGH, AlarmEvaluator.classify(highReading, onlyHigh, now))
        assertEquals(AlarmType.VERY_HIGH, AlarmEvaluator.classify(veryHighReading, onlyHigh, now))

        val neither = thresholds.copy(lowAlarmEnabled = false, highAlarmEnabled = false, fastTrendAlert = false)
        assertEquals(AlarmType.NONE, AlarmEvaluator.classify(lowReading, neither, now))
        assertEquals(AlarmType.NONE, AlarmEvaluator.classify(highReading, neither, now))
    }

    @Test
    fun periodicWatchPushSupports5_10_15_30MinutesAndWorksWithoutAlarms() {
        val reading = GlucoseReading(115, now, TrendArrow.STABLE)
        val off = AlarmThresholds(enabled = false, watchForwardingEnabled = true, periodicWatchPushMinutes = 0)
        assertFalse(AlarmEvaluator.shouldSendPeriodicWatchPush(reading, off, 0L, now))

        for (minutes in listOf(5, 10, 15, 30)) {
            val cfg = AlarmThresholds(
                enabled = false,
                lowAlarmEnabled = false,
                highAlarmEnabled = false,
                watchForwardingEnabled = true,
                periodicWatchPushMinutes = minutes
            )
            // First push fires immediately
            assertTrue(AlarmEvaluator.shouldSendPeriodicWatchPush(reading, cfg, 0L, now))
            // Too early -> false
            assertFalse(
                AlarmEvaluator.shouldSendPeriodicWatchPush(
                    reading,
                    cfg,
                    now - (minutes - 1) * 60_000L,
                    now
                )
            )
            // Within 15s jitter window -> true
            assertTrue(
                AlarmEvaluator.shouldSendPeriodicWatchPush(
                    reading,
                    cfg,
                    now - (minutes * 60_000L - 10_000L),
                    now
                )
            )
            // Exact interval -> true
            assertTrue(
                AlarmEvaluator.shouldSendPeriodicWatchPush(
                    reading,
                    cfg,
                    now - minutes * 60_000L,
                    now
                )
            )
            // Forwarding disabled -> false
            assertFalse(
                AlarmEvaluator.shouldSendPeriodicWatchPush(
                    reading,
                    cfg.copy(watchForwardingEnabled = false),
                    0L,
                    now
                )
            )
        }
    }

    @Test
    fun formatsWatchPushAndAlarmWithValueTrendAndHighLowStatus() {
        val plainThresholds = thresholds.copy(watchDisplayStyle = WatchDisplayStyle.PLAIN)

        val stableNormal = WatchMessageFormatter.formatSnapshot(
            reading = GlucoseReading(118, now, TrendArrow.STABLE),
            unit = GlucoseUnit.MG_DL,
            thresholds = plainThresholds
        )
        assertEquals("118  Stabil →", stableNormal.title)
        assertEquals("118  Stabil →", stableNormal.body)

        val risingNormal = WatchMessageFormatter.formatSnapshot(
            reading = GlucoseReading(135, now, TrendArrow.RISING),
            unit = GlucoseUnit.MG_DL,
            thresholds = plainThresholds
        )
        assertEquals("135  Steigend ↗", risingNormal.title)
        assertEquals("135  Steigend ↗", risingNormal.body)

        val highRising = WatchMessageFormatter.formatSnapshot(
            reading = GlucoseReading(215, now, TrendArrow.RISING),
            unit = GlucoseUnit.MG_DL,
            thresholds = plainThresholds
        )
        assertEquals("215  HOCH", highRising.title)
        assertEquals("215  HOCH · Steigend ↗", highRising.body)

        val lowFalling = WatchMessageFormatter.formatSnapshot(
            reading = GlucoseReading(64, now, TrendArrow.FALLING),
            unit = GlucoseUnit.MG_DL,
            thresholds = plainThresholds
        )
        assertEquals("64  NIEDRIG", lowFalling.title)
        assertEquals("64  NIEDRIG · Fallend ↘", lowFalling.body)

        val veryLowAlarm = WatchMessageFormatter.formatAlarm(
            alarmType = AlarmType.VERY_LOW,
            reading = GlucoseReading(52, now, TrendArrow.FALLING_FAST),
            unit = GlucoseUnit.MG_DL,
            thresholds = plainThresholds,
            nowMs = now
        )
        assertEquals("52  SEHR NIEDRIG", veryLowAlarm.title)
        assertEquals("52  SEHR NIEDRIG · Fallend ↓↓", veryLowAlarm.body)
    }

    @Test
    fun resolvesPerPatientWidgetSnapshotsAndColorsIndependently() {
        val mama = PatientInfo("p1", "Mama")
        val papa = PatientInfo("p2", "Papa")
        val mamaSnap = PatientSnapshot(mama, GlucoseReading(112, now, TrendArrow.STABLE))
        val papaSnap = PatientSnapshot(papa, GlucoseReading(52, now, TrendArrow.FALLING_FAST))

        val appState = AppState(
            config = AppConfig(patientId = "p1", patientName = "Mama", alarms = thresholds),
            latestReading = mamaSnap.latestReading,
            patients = listOf(mama, papa),
            patientSnapshots = mapOf("p1" to mamaSnap, "p2" to papaSnap)
        )

        val defaultWidgetSnap = appState.snapshotForPatient("")
        assertEquals("Mama", defaultWidgetSnap?.patient?.displayName)
        assertEquals(112, defaultWidgetSnap?.latestReading?.mgDl)
        assertEquals(0xFF22C55E.toInt(), defaultWidgetSnap?.classifyColorArgb(thresholds, now))

        val papaWidgetSnap = appState.snapshotForPatient("p2")
        assertEquals("Papa", papaWidgetSnap?.patient?.displayName)
        assertEquals(52, papaWidgetSnap?.latestReading?.mgDl)
        assertEquals(0xFFEF4444.toInt(), papaWidgetSnap?.classifyColorArgb(thresholds, now))
    }

    @Test
    fun formatsMultiPersonSmartwatchPushAndAlarmWithPersonName() {
        val plain = thresholds.copy(watchDisplayStyle = WatchDisplayStyle.PLAIN)

        val push = WatchMessageFormatter.formatSnapshot(
            reading = GlucoseReading(118, now, TrendArrow.STABLE),
            unit = GlucoseUnit.MG_DL,
            thresholds = plain,
            personName = "Mama"
        )
        assertEquals("Mama · 118  Stabil →", push.title)
        assertEquals("Mama: 118  Stabil →", push.body)

        val alarm = WatchMessageFormatter.formatAlarm(
            alarmType = AlarmType.LOW,
            reading = GlucoseReading(64, now, TrendArrow.FALLING),
            unit = GlucoseUnit.MG_DL,
            thresholds = plain,
            nowMs = now,
            personName = "Papa"
        )
        assertEquals("Papa · 64  NIEDRIG", alarm.title)
        assertEquals("Papa: 64  NIEDRIG · Fallend ↘", alarm.body)
    }

    @Test
    fun effectiveAccountsSupportsMultiAccountAndLegacyFallback() {
        val legacyCfg = AppConfig(email = "solo@example.com", password = "secret")
        assertEquals(1, legacyCfg.effectiveAccounts().size)
        assertEquals(AppConfig.PRIMARY_ACCOUNT_ID, legacyCfg.effectiveAccounts().first().id)

        val multiCfg = AppConfig(
            accounts = listOf(
                LibreAccount(id = "acc1", label = "Mama", email = "mama@example.com", password = "pw1"),
                LibreAccount(id = "acc2", label = "Papa", email = "papa@example.com", password = "pw2")
            )
        )
        assertEquals(2, multiCfg.effectiveAccounts().size)
        assertEquals("Mama", multiCfg.effectiveAccounts()[0].displayLabel())
        assertEquals("Papa", multiCfg.effectiveAccounts()[1].displayLabel())
    }

    @Test
    fun computesClockAlignedThreeHourTicksAcross24HourWindow() {
        val utc = java.util.TimeZone.getTimeZone("UTC")
        val cal = java.util.Calendar.getInstance(utc).apply {
            set(2026, java.util.Calendar.NOVEMBER, 22, 17, 54, 0)
            set(java.util.Calendar.MILLISECOND, 0)
        }
        val endMs = cal.timeInMillis
        val startMs = endMs - ChartTimeScale.WINDOW_24H_MS

        val ticks = ChartTimeScale.computeThreeHourTicks(startMs, endMs, utc)
        assertEquals(8, ticks.size)
        val labels = ticks.map { ChartTimeScale.formatTickHour(it, utc) }
        assertEquals(
            listOf("18:00", "21:00", "00:00", "03:00", "06:00", "09:00", "12:00", "15:00"),
            labels
        )
        assertTrue(ticks.all { it in startMs..endMs })
    }
}
