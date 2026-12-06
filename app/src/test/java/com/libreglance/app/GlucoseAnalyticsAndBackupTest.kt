package com.libreglance.app

import com.libreglance.app.data.BackupCodec
import com.libreglance.app.data.ClinicalSeverity
import com.libreglance.app.data.ExternalGlucoseBroadcaster
import com.libreglance.app.data.GlucoseLogAnalytics
import com.libreglance.app.data.GlucoseLogEntry
import com.libreglance.app.data.MedicalAnalysisEngine
import com.libreglance.app.model.AlarmThresholds
import com.libreglance.app.model.AppConfig
import com.libreglance.app.model.CareEvent
import com.libreglance.app.model.CareEventTemplate
import com.libreglance.app.model.GlucoseReading
import com.libreglance.app.model.GlucoseUnit
import com.libreglance.app.model.PersonProfile
import com.libreglance.app.model.ProfilePreset
import com.libreglance.app.model.TrendArrow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar
import java.util.TimeZone

class GlucoseAnalyticsAndBackupTest {

    @Test
    fun cvPercentCalculatesCoefficientOfVariationAccurately() {
        val t0 = 1_700_000_000_000L
        val entries = listOf(
            GlucoseLogEntry(t0, "p1", "Max", 100),
            GlucoseLogEntry(t0 + 60_000L, "p1", "Max", 140)
        )
        // Mean = 120, SD = 20 -> CV = 20 / 120 * 100 = 16.666...%
        val stats = GlucoseLogAnalytics.computeStats(entries, AlarmThresholds())!!
        assertEquals(120.0, stats.averageMgDl, 0.01)
        assertEquals(20.0, stats.stdDevMgDl, 0.01)
        assertEquals(16.67, stats.cvPercent, 0.1)
    }

    @Test
    fun agpProfileComputesMultiDayPercentiles() {
        val tz = TimeZone.getTimeZone("UTC")
        val cal = Calendar.getInstance(tz).apply {
            set(2026, Calendar.NOVEMBER, 1, 8, 10, 0)
            set(Calendar.MILLISECOND, 0)
        }
        val entries = listOf(80, 100, 120, 140, 180).mapIndexed { dayIdx, mgDl ->
            val dayTs = cal.timeInMillis + dayIdx * 24L * 3_600_000L
            GlucoseLogEntry(dayTs, "p1", "Max", mgDl)
        }
        val buckets = GlucoseLogAnalytics.computeAgpProfile(entries, bucketMinutes = 30, timeZone = tz)
        assertEquals(1, buckets.size)
        val b = buckets.first()
        assertEquals(8 * 60 + 15, b.minuteOfDay)
        assertEquals(5, b.count)
        assertEquals(120f, b.p50, 0.01f)
        assertEquals(100f, b.p25, 0.01f)
        assertEquals(140f, b.p75, 0.01f)
        assertTrue(b.p5 < b.p25 && b.p75 < b.p95)
    }

    @Test
    fun insulinCareEventFormatsIEAndComputes3HourGlucoseImpact() {
        val t0 = 1_700_000_000_000L
        val bolus = CareEvent(
            id = "ev_bolus_1",
            timestampMs = t0,
            patientId = "p1",
            patientName = "Max",
            template = CareEventTemplate.BOLUS_INSULIN,
            amountValue = 6,
            note = "NovoRapid"
        )
        assertTrue(bolus.formattedSummaryDe().contains("6 IE"))

        val readings = listOf(
            GlucoseLogEntry(t0 - 5 * 60_000L, "p1", "Max", 210),
            GlucoseLogEntry(t0 + 60 * 60_000L, "p1", "Max", 165),
            GlucoseLogEntry(t0 + 150 * 60_000L, "p1", "Max", 118)
        )
        val impact = GlucoseLogAnalytics.computeEventGlucoseImpact(bolus, readings)
        assertNotNull(impact)
        assertEquals(210, impact!!.startMgDl)
        assertEquals(118, impact.peakOrEndMgDl)
        assertEquals(-92, impact.deltaMgDl)
    }

    @Test
    fun csvRoundTripPreservesEntriesAndEvents() {
        val t0 = 1_700_000_000_000L
        val entry = GlucoseLogEntry(
            timestampMs = t0,
            patientId = "pat-1",
            patientName = "Oma, Anna",
            mgDl = 142,
            trendCode = TrendArrow.RISING.code,
            deltaMgDl = 6,
            sensorSerial = "SN123"
        )
        val event = CareEvent(
            id = "ev_1",
            timestampMs = t0,
            endTimestampMs = t0 + 1800_000L,
            patientId = "pat-1",
            patientName = "Oma, Anna",
            template = CareEventTemplate.BREAKFAST,
            amountValue = 45,
            note = "Vollkornbrot, Käse",
            source = "Manuell"
        )

        val csvEntries = GlucoseLogAnalytics.formatCsv(listOf(entry))
        val parsedEntry = csvEntries.lineSequence().mapNotNull { GlucoseLogAnalytics.parseCsvLine(it) }.single()
        assertEquals(entry.mgDl, parsedEntry.mgDl)
        assertEquals(entry.patientName, parsedEntry.patientName)
        assertEquals(entry.trendCode, parsedEntry.trendCode)
        assertEquals(entry.deltaMgDl, parsedEntry.deltaMgDl)

        val csvEvents = GlucoseLogAnalytics.formatEventsCsv(listOf(event))
        val parsedEvent = csvEvents.lineSequence().mapNotNull { GlucoseLogAnalytics.parseEventCsvLine(it) }.single()
        assertEquals(event.id, parsedEvent.id)
        assertEquals(event.template, parsedEvent.template)
        assertEquals(event.amountValue, parsedEvent.amountValue)
        assertEquals(event.note, parsedEvent.note)
    }

    @Test
    fun backupJsonRoundTripExcludesSecretCredentialsAndRestoresData() {
        val t0 = 1_700_000_000_000L
        val cfg = AppConfig(
            email = "secret@example.com",
            password = "superSecretPassword123!",
            unit = GlucoseUnit.MMOL_L,
            chartRangeHours = 6,
            widgetChartRangeHours = 3,
            pollIntervalMinutes = 2,
            alarms = AlarmThresholds(
                veryLowMgDl = 58,
                nightModeEnabled = true,
                externalBroadcastEnabled = true
            )
        )
        val prof = PersonProfile.fromPreset(
            id = "custom_1",
            displayName = "Opa Klaus",
            preset = ProfilePreset.SENIOR,
            therapyNotes = "Abends Basal",
            isCustomCreated = true
        )
        val ev = CareEvent(
            id = "ev_ins_1",
            timestampMs = t0,
            patientId = "custom_1",
            patientName = "Opa Klaus",
            template = CareEventTemplate.BASAL_INSULIN,
            amountValue = 12,
            note = "Tresiba"
        )
        val gl = GlucoseLogEntry(t0, "custom_1", "Opa Klaus", 132, TrendArrow.STABLE.code, 1, "SER")

        val json = BackupCodec.encodeBackupJson(cfg, listOf(prof), listOf(ev), listOf(gl), exportedAtMs = t0)
        assertFalse(json.contains("superSecretPassword123!"))
        assertFalse(json.contains("secret@example.com"))

        val restored = BackupCodec.decodeBackupOrCsv(json, AppConfig())
        assertNotNull(restored)
        assertEquals(GlucoseUnit.MMOL_L, restored!!.config!!.unit)
        assertEquals(6, restored.config!!.chartRangeHours)
        assertEquals(3, restored.config!!.widgetChartRangeHours)
        assertTrue(restored.config!!.alarms.nightModeEnabled)
        assertTrue(restored.config!!.alarms.externalBroadcastEnabled)
        assertEquals(1, restored.profiles.size)
        assertEquals("Opa Klaus", restored.profiles[0].displayName)
        assertEquals(1, restored.events.size)
        assertEquals(CareEventTemplate.BASAL_INSULIN, restored.events[0].template)
        assertEquals(1, restored.entries.size)
        assertEquals(132, restored.entries[0].mgDl)
    }

    @Test
    fun externalBroadcasterMapsTrendsToXDripSlopes() {
        assertEquals("DoubleUp", ExternalGlucoseBroadcaster.slopeNameFor(TrendArrow.RISING_FAST))
        assertEquals("FortyFiveUp", ExternalGlucoseBroadcaster.slopeNameFor(TrendArrow.RISING))
        assertEquals("Flat", ExternalGlucoseBroadcaster.slopeNameFor(TrendArrow.STABLE))
        assertEquals("FortyFiveDown", ExternalGlucoseBroadcaster.slopeNameFor(TrendArrow.FALLING))
        assertEquals("DoubleDown", ExternalGlucoseBroadcaster.slopeNameFor(TrendArrow.FALLING_FAST))
        assertEquals("NONE", ExternalGlucoseBroadcaster.slopeNameFor(TrendArrow.UNKNOWN))

        val reading = GlucoseReading(mgDl = 120, timestampMs = 1_700_000_000_000L, trend = TrendArrow.FALLING, deltaMgDl = -10)
        assertEquals(-2.0, ExternalGlucoseBroadcaster.slopePerMinuteFor(reading), 0.001)
    }

    @Test
    fun medicalAnalysisEngineDetectsEpisodesPhasesAndFindings() {
        val tz = TimeZone.getTimeZone("UTC")
        val cal = Calendar.getInstance(tz).apply {
            set(2026, Calendar.DECEMBER, 1, 2, 0, 0)
            set(Calendar.MILLISECOND, 0)
        }
        val base = cal.timeInMillis
        val entries = listOf(
            // Nocturnal severe hypo episode at 02:00 - 02:15
            GlucoseLogEntry(base, "p1", "Anna", 64),
            GlucoseLogEntry(base + 5 * 60_000L, "p1", "Anna", 52),
            GlucoseLogEntry(base + 15 * 60_000L, "p1", "Anna", 66),
            // Morning stable values at 08:00 - 08:30
            GlucoseLogEntry(base + 6 * 3_600_000L, "p1", "Anna", 112),
            GlucoseLogEntry(base + 6 * 3_600_000L + 15 * 60_000L, "p1", "Anna", 118),
            // Afternoon hyper episode at 14:00 - 14:30
            GlucoseLogEntry(base + 12 * 3_600_000L, "p1", "Anna", 195),
            GlucoseLogEntry(base + 12 * 3_600_000L + 15 * 60_000L, "p1", "Anna", 262),
            GlucoseLogEntry(base + 12 * 3_600_000L + 30 * 60_000L, "p1", "Anna", 210),
            // Next day stable values
            GlucoseLogEntry(base + 24 * 3_600_000L + 9 * 3_600_000L, "p1", "Anna", 105),
            GlucoseLogEntry(base + 24 * 3_600_000L + 10 * 3_600_000L, "p1", "Anna", 110)
        )

        val summary = MedicalAnalysisEngine.analyze(
            entries = entries,
            thresholds = AlarmThresholds(),
            unit = GlucoseUnit.MG_DL,
            timeZone = tz
        )
        assertNotNull(summary)
        summary!!
        assertEquals(2, summary.activeDays)
        assertEquals(2, summary.dailySummaries.size)
        assertEquals(1, summary.hypoEpisodes.size)
        assertEquals(1, summary.nocturnalHypoCount)
        assertEquals(1, summary.severeHypoCount)
        assertEquals(1, summary.hyperEpisodes.size)
        assertEquals(1, summary.severeHyperCount)
        assertTrue(summary.phases.size >= 3)
        assertTrue(summary.findings.any { it.severity == ClinicalSeverity.WARNING })
        assertTrue(summary.overallGradeDe.contains("Hypoglykämie"))
    }
}
