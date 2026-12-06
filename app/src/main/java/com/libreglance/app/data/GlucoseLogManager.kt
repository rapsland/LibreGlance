package com.libreglance.app.data

import android.content.Context
import com.libreglance.app.model.AlarmThresholds
import com.libreglance.app.model.CareEvent
import com.libreglance.app.model.CareEventCategory
import com.libreglance.app.model.CareEventTemplate
import com.libreglance.app.model.ChartTimeScale
import com.libreglance.app.model.GlucosePoint
import com.libreglance.app.model.GlucoseReading
import com.libreglance.app.model.GlucoseUnit
import com.libreglance.app.model.PatientInfo
import com.libreglance.app.model.PersonProfile
import com.libreglance.app.model.TrendArrow
import java.io.File
import java.io.OutputStream
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import kotlin.math.abs
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sqrt

data class GlucoseLogEntry(
    val timestampMs: Long,
    val patientId: String,
    val patientName: String,
    val mgDl: Int,
    val trendCode: Int = TrendArrow.UNKNOWN.code,
    val deltaMgDl: Int? = null,
    val sensorSerial: String = ""
) {
    fun key(): String = "$patientId:$timestampMs"

    fun trend(): TrendArrow = TrendArrow.fromCode(trendCode)
}

data class GlucoseAnalysisStats(
    val count: Int,
    val averageMgDl: Double,
    val stdDevMgDl: Double,
    val cvPercent: Double,
    val gmiPercent: Double,
    val minMgDl: Int,
    val maxMgDl: Int,
    val veryLowPct: Double,
    val lowPct: Double,
    val inRangePct: Double,
    val highPct: Double,
    val veryHighPct: Double,
    val firstTimestampMs: Long,
    val lastTimestampMs: Long
)

data class AgpBucket(
    val minuteOfDay: Int,
    val count: Int,
    val p5: Float,
    val p25: Float,
    val p50: Float,
    val p75: Float,
    val p95: Float
)

data class TimeOfDayBlockStats(
    val labelDe: String,
    val count: Int,
    val averageMgDl: Double,
    val inRangePct: Double
)

data class EventGlucoseImpact(
    val startMgDl: Int,
    val peakOrEndMgDl: Int,
    val deltaMgDl: Int
)

object GlucoseLogAnalytics {

    fun computeTimeOfDayBlocks(
        entries: List<GlucoseLogEntry>,
        thresholds: AlarmThresholds,
        timeZone: TimeZone = TimeZone.getDefault()
    ): List<TimeOfDayBlockStats> {
        if (entries.isEmpty()) return emptyList()
        val cal = Calendar.getInstance(timeZone)
        val buckets = Array(4) { ArrayList<Int>() }
        for (e in entries) {
            cal.timeInMillis = e.timestampMs
            val h = cal.get(Calendar.HOUR_OF_DAY)
            val idx = (h / 6).coerceIn(0, 3)
            buckets[idx].add(e.mgDl)
        }
        val names = listOf("Nacht 00–06", "Morgen 06–12", "Nachm. 12–18", "Abend 18–24")
        return names.mapIndexedNotNull { idx, label ->
            val vals = buckets[idx]
            if (vals.isEmpty()) null
            else {
                val avg = vals.average()
                val ok = vals.count { it in (thresholds.lowMgDl + 1) until thresholds.highMgDl }
                TimeOfDayBlockStats(
                    labelDe = label,
                    count = vals.size,
                    averageMgDl = avg,
                    inRangePct = ok * 100.0 / vals.size
                )
            }
        }
    }

    fun computeAvailableDayStartsMs(
        entries: List<GlucoseLogEntry>,
        events: List<CareEvent>,
        nowMs: Long = System.currentTimeMillis(),
        timeZone: TimeZone = TimeZone.getDefault()
    ): List<Long> {
        fun dayStartOf(ts: Long): Long {
            return Calendar.getInstance(timeZone).apply {
                timeInMillis = ts
                set(Calendar.HOUR_OF_DAY, 0)
                set(Calendar.MINUTE, 0)
                set(Calendar.SECOND, 0)
                set(Calendar.MILLISECOND, 0)
            }.timeInMillis
        }
        val set = LinkedHashSet<Long>()
        set.add(dayStartOf(nowMs))
        for (e in entries) set.add(dayStartOf(e.timestampMs))
        for (ev in events) set.add(dayStartOf(ev.timestampMs))
        return set.sortedDescending()
    }

    fun computeEventGlucoseImpact(
        event: CareEvent,
        sortedEntries: List<GlucoseLogEntry>
    ): EventGlucoseImpact? {
        if (sortedEntries.isEmpty() || event.template == CareEventTemplate.DAILY_STEPS) return null
        val startCandidates = sortedEntries.filter {
            it.timestampMs in (event.timestampMs - 20 * 60_000L)..(event.timestampMs + 20 * 60_000L)
        }
        val startEntry = startCandidates.minByOrNull { abs(it.timestampMs - event.timestampMs) } ?: return null

        val windowEndMs = when (event.template.category) {
            CareEventCategory.SLEEP -> event.endTimestampMs.coerceAtLeast(event.timestampMs + 60 * 60_000L)
            CareEventCategory.ACTIVITY -> maxOf(event.endTimestampMs, event.timestampMs + 90 * 60_000L)
            CareEventCategory.INSULIN -> event.timestampMs + 180 * 60_000L
            else -> event.timestampMs + 120 * 60_000L
        }
        val afterCandidates = sortedEntries.filter {
            it.timestampMs in (event.timestampMs + 20 * 60_000L)..windowEndMs
        }
        if (afterCandidates.isEmpty()) return null

        val targetEntry = when (event.template.category) {
            CareEventCategory.MEAL, CareEventCategory.DRINK ->
                afterCandidates.maxByOrNull { it.mgDl } ?: afterCandidates.last()
            CareEventCategory.ACTIVITY, CareEventCategory.INSULIN ->
                afterCandidates.minByOrNull { it.mgDl } ?: afterCandidates.last()
            CareEventCategory.SLEEP ->
                afterCandidates.last()
        }
        return EventGlucoseImpact(
            startMgDl = startEntry.mgDl,
            peakOrEndMgDl = targetEntry.mgDl,
            deltaMgDl = targetEntry.mgDl - startEntry.mgDl
        )
    }

    fun computeStats(entries: List<GlucoseLogEntry>, thresholds: AlarmThresholds): GlucoseAnalysisStats? {
        if (entries.isEmpty()) return null
        val n = entries.size
        var sum = 0.0
        var minVal = Int.MAX_VALUE
        var maxVal = Int.MIN_VALUE
        var veryLow = 0
        var low = 0
        var inRange = 0
        var high = 0
        var veryHigh = 0
        var firstTs = Long.MAX_VALUE
        var lastTs = Long.MIN_VALUE

        for (e in entries) {
            val v = e.mgDl
            sum += v
            if (v < minVal) minVal = v
            if (v > maxVal) maxVal = v
            if (e.timestampMs < firstTs) firstTs = e.timestampMs
            if (e.timestampMs > lastTs) lastTs = e.timestampMs

            when {
                v <= thresholds.veryLowMgDl -> veryLow++
                v <= thresholds.lowMgDl -> low++
                v >= thresholds.veryHighMgDl -> veryHigh++
                v >= thresholds.highMgDl -> high++
                else -> inRange++
            }
        }

        val mean = sum / n.toDouble()
        var sqDiff = 0.0
        for (e in entries) {
            sqDiff += (e.mgDl - mean).pow(2)
        }
        val sd = sqrt(sqDiff / n.toDouble())
        val cv = if (mean > 0.0) (sd / mean) * 100.0 else 0.0
        // Glucose Management Indicator (GMI) formula (Bergenstal et al.)
        val gmi = 3.31 + 0.02392 * mean

        return GlucoseAnalysisStats(
            count = n,
            averageMgDl = mean,
            stdDevMgDl = sd,
            cvPercent = cv,
            gmiPercent = gmi,
            minMgDl = minVal,
            maxMgDl = maxVal,
            veryLowPct = veryLow * 100.0 / n,
            lowPct = low * 100.0 / n,
            inRangePct = inRange * 100.0 / n,
            highPct = high * 100.0 / n,
            veryHighPct = veryHigh * 100.0 / n,
            firstTimestampMs = firstTs,
            lastTimestampMs = lastTs
        )
    }

    /**
     * Computes Ambulatory Glucose Profile (AGP) percentile curves across a 24h day
     * in `bucketMinutes` increments (default 30 min = 48 slots across 00:00..24:00).
     */
    fun computeAgpProfile(
        entries: List<GlucoseLogEntry>,
        bucketMinutes: Int = 30,
        timeZone: TimeZone = TimeZone.getDefault()
    ): List<AgpBucket> {
        if (entries.isEmpty()) return emptyList()
        val stepMin = bucketMinutes.coerceIn(15, 120)
        val slotCount = (24 * 60) / stepMin
        val slots = Array(slotCount) { ArrayList<Int>() }
        val cal = Calendar.getInstance(timeZone)

        for (e in entries) {
            cal.timeInMillis = e.timestampMs
            val minOfDay = cal.get(Calendar.HOUR_OF_DAY) * 60 + cal.get(Calendar.MINUTE)
            val idx = (minOfDay / stepMin).coerceIn(0, slotCount - 1)
            slots[idx].add(e.mgDl)
        }

        val out = ArrayList<AgpBucket>(slotCount)
        for (idx in 0 until slotCount) {
            val vals = slots[idx]
            if (vals.isEmpty()) continue
            vals.sort()
            out.add(
                AgpBucket(
                    minuteOfDay = idx * stepMin + stepMin / 2,
                    count = vals.size,
                    p5 = percentile(vals, 0.05f),
                    p25 = percentile(vals, 0.25f),
                    p50 = percentile(vals, 0.50f),
                    p75 = percentile(vals, 0.75f),
                    p95 = percentile(vals, 0.95f)
                )
            )
        }
        return out
    }

    private fun percentile(sortedValues: List<Int>, q: Float): Float {
        if (sortedValues.isEmpty()) return 0f
        if (sortedValues.size == 1) return sortedValues[0].toFloat()
        val pos = q.coerceIn(0f, 1f) * (sortedValues.size - 1)
        val lo = pos.toInt()
        val hi = (lo + 1).coerceAtMost(sortedValues.lastIndex)
        val frac = pos - lo
        return sortedValues[lo] + (sortedValues[hi] - sortedValues[lo]) * frac
    }

    fun formatCsv(entries: List<GlucoseLogEntry>, unit: GlucoseUnit = GlucoseUnit.MG_DL): String {
        val dateFmt = SimpleDateFormat("yyyy-MM-dd", Locale.GERMANY)
        val timeFmt = SimpleDateFormat("HH:mm:ss", Locale.GERMANY)
        val sb = StringBuilder()
        // UTF-8 BOM for clean Excel import + standard header
        sb.append('\uFEFF')
        sb.append("timestamp_ms,date,time,patient_id,patient_name,mg_dl,mmol_l,trend,delta_mg_dl,sensor_serial\n")
        for (e in entries.sortedBy { it.timestampMs }) {
            val d = Date(e.timestampMs)
            val mmolStr = String.format(Locale.US, "%.1f", e.mgDl / 18.0182)
            val trendLabel = e.trend().labelDe
            val deltaStr = e.deltaMgDl?.toString().orEmpty()
            sb.append(e.timestampMs).append(',')
                .append(dateFmt.format(d)).append(',')
                .append(timeFmt.format(d)).append(',')
                .append(csvEscape(e.patientId)).append(',')
                .append(csvEscape(e.patientName)).append(',')
                .append(e.mgDl).append(',')
                .append(mmolStr).append(',')
                .append(csvEscape(trendLabel)).append(',')
                .append(deltaStr).append(',')
                .append(csvEscape(e.sensorSerial))
                .append('\n')
        }
        return sb.toString()
    }

    fun parseCsvLine(line: String): GlucoseLogEntry? {
        if (line.isBlank()) return null
        val trimmed = line.trimStart('\uFEFF').trim()
        if (trimmed.startsWith("timestamp_ms")) return null
        val cols = splitCsvRow(trimmed)
        if (cols.size < 6) return null
        val ts = cols[0].toLongOrNull() ?: return null
        val patId = cols[3]
        val patName = cols[4]
        val mgDl = cols[5].toIntOrNull() ?: return null
        val trendCode = if (cols.size >= 8) {
            cols[7].toIntOrNull()
                ?: TrendArrow.entries.firstOrNull { it.labelDe.equals(cols[7], ignoreCase = true) }?.code
                ?: TrendArrow.UNKNOWN.code
        } else TrendArrow.UNKNOWN.code
        val delta = if (cols.size >= 9) cols[8].toIntOrNull() else null
        val serial = if (cols.size >= 10) cols[9] else ""
        return GlucoseLogEntry(
            timestampMs = ts,
            patientId = patId,
            patientName = patName,
            mgDl = mgDl,
            trendCode = trendCode,
            deltaMgDl = delta,
            sensorSerial = serial
        )
    }

    fun formatEventsCsv(events: List<CareEvent>): String {
        val sb = StringBuilder()
        sb.append('\uFEFF')
        sb.append("id,timestamp_ms,end_timestamp_ms,patient_id,patient_name,template,amount,note,source\n")
        for (ev in events.sortedBy { it.timestampMs }) {
            sb.append(csvEscape(ev.id)).append(',')
                .append(ev.timestampMs).append(',')
                .append(ev.endTimestampMs).append(',')
                .append(csvEscape(ev.patientId)).append(',')
                .append(csvEscape(ev.patientName)).append(',')
                .append(ev.template.name).append(',')
                .append(ev.amountValue).append(',')
                .append(csvEscape(ev.note)).append(',')
                .append(csvEscape(ev.source))
                .append('\n')
        }
        return sb.toString()
    }

    fun parseEventCsvLine(line: String): CareEvent? {
        if (line.isBlank()) return null
        val trimmed = line.trimStart('\uFEFF').trim()
        if (trimmed.startsWith("id,timestamp_ms")) return null
        val cols = splitCsvRow(trimmed)
        if (cols.size < 9) return null
        val id = cols[0].ifBlank { return null }
        val startMs = cols[1].toLongOrNull() ?: return null
        val endMs = cols[2].toLongOrNull() ?: startMs
        val patId = cols[3]
        val patName = cols[4]
        val template = CareEventTemplate.entries.firstOrNull { it.name == cols[5] } ?: return null
        val amount = cols[6].toIntOrNull() ?: 0
        val note = cols[7]
        val source = cols[8].ifBlank { "Manuell" }
        return CareEvent(
            id = id,
            timestampMs = startMs,
            endTimestampMs = endMs,
            patientId = patId,
            patientName = patName,
            template = template,
            amountValue = amount,
            note = note,
            source = source
        )
    }

    private fun csvEscape(raw: String): String {
        val needsQuotes = raw.contains(',') || raw.contains('"') || raw.contains('\n') || raw.contains('\r')
        if (!needsQuotes) return raw
        return "\"" + raw.replace("\"", "\"\"") + "\""
    }

    private fun splitCsvRow(row: String): List<String> {
        val result = ArrayList<String>()
        val cur = StringBuilder()
        var inQuotes = false
        var i = 0
        while (i < row.length) {
            val ch = row[i]
            if (inQuotes) {
                if (ch == '"') {
                    if (i + 1 < row.length && row[i + 1] == '"') {
                        cur.append('"')
                        i++
                    } else {
                        inQuotes = false
                    }
                } else {
                    cur.append(ch)
                }
            } else {
                when (ch) {
                    '"' -> inQuotes = true
                    ',' -> {
                        result.add(cur.toString())
                        cur.clear()
                    }
                    else -> cur.append(ch)
                }
            }
            i++
        }
        result.add(cur.toString())
        return result
    }
}

/**
 * SQLite-backed glucose & diary log manager with automatic one-time migration
 * from legacy `<filesDir>/glucose_log.csv` & `events_log.csv`, plus CSV/PDF report generation.
 */
class GlucoseLogManager(context: Context) {
    private val appContext = context.applicationContext
    private val legacyLogFile: File = File(appContext.filesDir, LOG_FILE_NAME)
    private val legacyEventsFile: File = File(appContext.filesDir, EVENTS_FILE_NAME)
    private val exportDir: File = File(appContext.cacheDir, "exports").apply { mkdirs() }
    private val db = GlucoseLogDatabase(appContext)

    @Volatile
    private var migrated = false

    @Synchronized
    private fun ensureMigrated() {
        if (migrated) return
        migrated = true

        if (legacyLogFile.exists()) {
            try {
                val legacyEntries = ArrayList<GlucoseLogEntry>()
                legacyLogFile.bufferedReader(Charsets.UTF_8).useLines { lines ->
                    lines.forEach { line ->
                        GlucoseLogAnalytics.parseCsvLine(line)?.let { legacyEntries.add(it) }
                    }
                }
                if (legacyEntries.isNotEmpty()) {
                    db.upsertEntries(legacyEntries)
                }
                val backupFile = File(appContext.filesDir, "$LOG_FILE_NAME.migrated")
                if (backupFile.exists()) backupFile.delete()
                legacyLogFile.renameTo(backupFile)
            } catch (_: Exception) {
            }
        }

        if (legacyEventsFile.exists()) {
            try {
                val legacyEvents = ArrayList<CareEvent>()
                legacyEventsFile.bufferedReader(Charsets.UTF_8).useLines { lines ->
                    lines.forEach { line ->
                        GlucoseLogAnalytics.parseEventCsvLine(line)?.let { legacyEvents.add(it) }
                    }
                }
                if (legacyEvents.isNotEmpty()) {
                    db.upsertEvents(legacyEvents)
                }
                val backupEvents = File(appContext.filesDir, "$EVENTS_FILE_NAME.migrated")
                if (backupEvents.exists()) backupEvents.delete()
                legacyEventsFile.renameTo(backupEvents)
            } catch (_: Exception) {
            }
        }
    }

    @Synchronized
    fun recordPatientData(
        patient: PatientInfo,
        reading: GlucoseReading?,
        graphPoints: List<GlucosePoint>
    ): Int {
        ensureMigrated()
        val patName = patient.displayName.ifBlank { patient.id.ifBlank { "Sensor" } }
        val batch = ArrayList<GlucoseLogEntry>(graphPoints.size + 1)

        for (pt in graphPoints) {
            batch.add(
                GlucoseLogEntry(
                    timestampMs = pt.timestampMs,
                    patientId = patient.id,
                    patientName = patName,
                    mgDl = pt.mgDl,
                    trendCode = TrendArrow.UNKNOWN.code,
                    deltaMgDl = null,
                    sensorSerial = reading?.sensorSerial.orEmpty()
                )
            )
        }

        if (reading != null) {
            batch.add(
                GlucoseLogEntry(
                    timestampMs = reading.timestampMs,
                    patientId = patient.id,
                    patientName = patName,
                    mgDl = reading.mgDl,
                    trendCode = reading.trend.code,
                    deltaMgDl = reading.deltaMgDl,
                    sensorSerial = reading.sensorSerial
                )
            )
        }

        return db.upsertEntries(batch)
    }

    @Synchronized
    fun importEntriesAndEvents(
        entries: List<GlucoseLogEntry>,
        events: List<CareEvent>
    ): Pair<Int, Int> {
        ensureMigrated()
        val importedEntries = if (entries.isNotEmpty()) db.upsertEntries(entries) else 0
        if (events.isNotEmpty()) {
            db.upsertEvents(events)
        }
        return importedEntries to events.size
    }

    @Synchronized
    fun getAllEntries(
        patientId: String? = null,
        sinceMs: Long? = null,
        untilMs: Long? = null
    ): List<GlucoseLogEntry> {
        ensureMigrated()
        return db.getEntries(patientId, sinceMs, untilMs)
    }

    @Synchronized
    fun upsertCareEvent(event: CareEvent) {
        ensureMigrated()
        db.upsertEvents(listOf(event))
    }

    @Synchronized
    fun upsertCareEvents(events: List<CareEvent>) {
        if (events.isEmpty()) return
        ensureMigrated()
        db.upsertEvents(events)
    }

    @Synchronized
    fun deleteCareEvent(eventId: String) {
        ensureMigrated()
        db.deleteEvent(eventId)
    }

    @Synchronized
    fun getCareEvents(
        patientId: String? = null,
        sinceMs: Long? = null,
        untilMs: Long? = null
    ): List<CareEvent> {
        ensureMigrated()
        return db.getEvents(patientId, sinceMs, untilMs)
    }

    @Synchronized
    fun totalEventCount(): Int {
        ensureMigrated()
        return db.countEvents()
    }

    @Synchronized
    fun totalEntryCount(): Int {
        ensureMigrated()
        return db.countEntries()
    }

    @Synchronized
    fun logFileSizeBytes(): Long {
        ensureMigrated()
        return db.dbFileSizeBytes()
    }

    fun writeCsvToStream(
        entries: List<GlucoseLogEntry>,
        unit: GlucoseUnit,
        outputStream: OutputStream,
        events: List<CareEvent> = emptyList()
    ) {
        val sb = StringBuilder(GlucoseLogAnalytics.formatCsv(entries, unit))
        if (events.isNotEmpty()) {
            val dateFmt = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.GERMANY)
            sb.append("\n# Tagebuch (Mahlzeiten, Getraenke, Aktivitaeten & Schlaf)\n")
            sb.append("start_time,end_time,person,category,type,amount,note,source\n")
            for (ev in events.sortedBy { it.timestampMs }) {
                sb.append(dateFmt.format(Date(ev.timestampMs))).append(',')
                    .append(dateFmt.format(Date(ev.endTimestampMs))).append(',')
                    .append(ev.patientName.replace(',', ' ')).append(',')
                    .append(ev.template.category.labelDe.replace(',', ' ')).append(',')
                    .append(ev.template.labelDe.replace(',', ' ')).append(',')
                    .append(ev.amountValue).append(',')
                    .append(ev.note.replace(',', ';')).append(',')
                    .append(ev.source.replace(',', ' '))
                    .append('\n')
            }
        }
        outputStream.bufferedWriter(Charsets.UTF_8).use { it.write(sb.toString()) }
    }

    fun createExportCsvFile(
        entries: List<GlucoseLogEntry>,
        unit: GlucoseUnit,
        fileName: String,
        events: List<CareEvent> = emptyList()
    ): File {
        exportDir.mkdirs()
        val file = File(exportDir, fileName)
        file.outputStream().use { writeCsvToStream(entries, unit, it, events) }
        return file
    }

    fun createExportPdfFile(
        entries: List<GlucoseLogEntry>,
        unit: GlucoseUnit,
        thresholds: AlarmThresholds,
        personLabel: String,
        rangeLabel: String,
        fileName: String,
        profile: PersonProfile? = null,
        events: List<CareEvent> = emptyList()
    ): File {
        exportDir.mkdirs()
        val file = File(exportDir, fileName)
        file.outputStream().use {
            writePdfToStream(entries, unit, thresholds, personLabel, rangeLabel, it, profile, events)
        }
        return file
    }

    fun writePdfToStream(
        entries: List<GlucoseLogEntry>,
        unit: GlucoseUnit,
        thresholds: AlarmThresholds,
        personLabel: String,
        rangeLabel: String,
        outputStream: OutputStream,
        profile: PersonProfile? = null,
        events: List<CareEvent> = emptyList()
    ) {
        PdfReportGenerator.writePdfToStream(
            entries = entries,
            unit = unit,
            thresholds = thresholds,
            personLabel = personLabel,
            rangeLabel = rangeLabel,
            outputStream = outputStream,
            profile = profile,
            events = events
        )
    }

    companion object {
        const val LOG_FILE_NAME = "glucose_log.csv"
        const val EVENTS_FILE_NAME = "events_log.csv"
    }
}
