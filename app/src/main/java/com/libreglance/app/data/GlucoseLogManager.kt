package com.libreglance.app.data

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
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
            else -> event.timestampMs + 120 * 60_000L
        }
        val afterCandidates = sortedEntries.filter {
            it.timestampMs in (event.timestampMs + 20 * 60_000L)..windowEndMs
        }
        if (afterCandidates.isEmpty()) return null

        val targetEntry = when (event.template.category) {
            CareEventCategory.MEAL, CareEventCategory.DRINK ->
                afterCandidates.maxByOrNull { it.mgDl } ?: afterCandidates.last()
            CareEventCategory.ACTIVITY ->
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
        // Glucose Management Indicator (GMI) formula (Bergenstal et al.)
        val gmi = 3.31 + 0.02392 * mean

        return GlucoseAnalysisStats(
            count = n,
            averageMgDl = mean,
            stdDevMgDl = sd,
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
 * Persistent append/merge log manager storing all Libre 3 glucose readings
 * in `<filesDir>/glucose_log.csv` and generating CSV & PDF reports on demand.
 */
class GlucoseLogManager(context: Context) {
    private val appContext = context.applicationContext
    val logFile: File = File(appContext.filesDir, LOG_FILE_NAME)
    val eventsFile: File = File(appContext.filesDir, EVENTS_FILE_NAME)
    private val exportDir: File = File(appContext.cacheDir, "exports").apply { mkdirs() }

    private val entriesMap = LinkedHashMap<String, GlucoseLogEntry>()
    private val eventsMap = LinkedHashMap<String, CareEvent>()
    private var loaded = false

    @Synchronized
    private fun ensureLoaded() {
        if (loaded) return
        loaded = true
        if (logFile.exists()) {
            try {
                logFile.bufferedReader(Charsets.UTF_8).useLines { lines ->
                    lines.forEach { line ->
                        val entry = GlucoseLogAnalytics.parseCsvLine(line)
                        if (entry != null) {
                            entriesMap[entry.key()] = entry
                        }
                    }
                }
            } catch (_: Exception) {
            }
        }
        if (eventsFile.exists()) {
            try {
                eventsFile.bufferedReader(Charsets.UTF_8).useLines { lines ->
                    lines.forEach { line ->
                        val ev = GlucoseLogAnalytics.parseEventCsvLine(line)
                        if (ev != null) {
                            eventsMap[ev.id] = ev
                        }
                    }
                }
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
        ensureLoaded()
        var changed = 0
        val patName = patient.displayName.ifBlank { patient.id.ifBlank { "Sensor" } }

        for (pt in graphPoints) {
            val candidate = GlucoseLogEntry(
                timestampMs = pt.timestampMs,
                patientId = patient.id,
                patientName = patName,
                mgDl = pt.mgDl,
                trendCode = TrendArrow.UNKNOWN.code,
                deltaMgDl = null,
                sensorSerial = reading?.sensorSerial.orEmpty()
            )
            val existing = entriesMap[candidate.key()]
            if (existing == null) {
                entriesMap[candidate.key()] = candidate
                changed++
            } else if (existing.patientName != patName && patName.isNotBlank()) {
                entriesMap[candidate.key()] = existing.copy(patientName = patName)
                changed++
            }
        }

        if (reading != null) {
            val readingEntry = GlucoseLogEntry(
                timestampMs = reading.timestampMs,
                patientId = patient.id,
                patientName = patName,
                mgDl = reading.mgDl,
                trendCode = reading.trend.code,
                deltaMgDl = reading.deltaMgDl,
                sensorSerial = reading.sensorSerial
            )
            val existing = entriesMap[readingEntry.key()]
            if (existing == null ||
                (existing.trendCode == TrendArrow.UNKNOWN.code && readingEntry.trendCode != TrendArrow.UNKNOWN.code) ||
                (existing.deltaMgDl == null && readingEntry.deltaMgDl != null)
            ) {
                entriesMap[readingEntry.key()] = readingEntry
                changed++
            }
        }

        if (changed > 0) {
            flushToDisk()
        }
        return changed
    }

    @Synchronized
    fun getAllEntries(
        patientId: String? = null,
        sinceMs: Long? = null,
        untilMs: Long? = null
    ): List<GlucoseLogEntry> {
        ensureLoaded()
        return entriesMap.values.filter { e ->
            (patientId.isNullOrBlank() || e.patientId == patientId) &&
                (sinceMs == null || e.timestampMs >= sinceMs) &&
                (untilMs == null || e.timestampMs <= untilMs)
        }.sortedBy { it.timestampMs }
    }

    @Synchronized
    fun upsertCareEvent(event: CareEvent) {
        ensureLoaded()
        eventsMap[event.id] = event
        flushEventsToDisk()
    }

    @Synchronized
    fun upsertCareEvents(events: List<CareEvent>) {
        if (events.isEmpty()) return
        ensureLoaded()
        for (ev in events) {
            eventsMap[ev.id] = ev
        }
        flushEventsToDisk()
    }

    @Synchronized
    fun deleteCareEvent(eventId: String) {
        ensureLoaded()
        if (eventsMap.remove(eventId) != null) {
            flushEventsToDisk()
        }
    }

    @Synchronized
    fun getCareEvents(
        patientId: String? = null,
        sinceMs: Long? = null,
        untilMs: Long? = null
    ): List<CareEvent> {
        ensureLoaded()
        return eventsMap.values.filter { ev ->
            (patientId.isNullOrBlank() || ev.patientId == patientId) &&
                (sinceMs == null || ev.endTimestampMs >= sinceMs) &&
                (untilMs == null || ev.timestampMs <= untilMs)
        }.sortedBy { it.timestampMs }
    }

    @Synchronized
    fun totalEventCount(): Int {
        ensureLoaded()
        return eventsMap.size
    }

    @Synchronized
    private fun flushEventsToDisk() {
        try {
            val csv = GlucoseLogAnalytics.formatEventsCsv(eventsMap.values.toList())
            val tmp = File(appContext.filesDir, "$EVENTS_FILE_NAME.tmp")
            tmp.writeText(csv, Charsets.UTF_8)
            if (!tmp.renameTo(eventsFile)) {
                eventsFile.writeText(csv, Charsets.UTF_8)
                tmp.delete()
            }
        } catch (_: Exception) {
        }
    }

    @Synchronized
    fun totalEntryCount(): Int {
        ensureLoaded()
        return entriesMap.size
    }

    @Synchronized
    fun logFileSizeBytes(): Long {
        return if (logFile.exists()) logFile.length() else 0L
    }

    @Synchronized
    private fun flushToDisk() {
        try {
            val sorted = entriesMap.values.sortedBy { it.timestampMs }
            val csv = GlucoseLogAnalytics.formatCsv(sorted)
            val tmp = File(appContext.filesDir, "$LOG_FILE_NAME.tmp")
            tmp.writeText(csv, Charsets.UTF_8)
            if (!tmp.renameTo(logFile)) {
                logFile.writeText(csv, Charsets.UTF_8)
                tmp.delete()
            }
        } catch (_: Exception) {
        }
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
        val sortedAsc = entries.sortedBy { it.timestampMs }
        val sortedDesc = sortedAsc.asReversed()
        val stats = GlucoseLogAnalytics.computeStats(sortedAsc, thresholds)

        val pageWidth = 595 // A4 at 72 dpi
        val pageHeight = 842
        val margin = 36f
        val contentWidth = pageWidth - margin * 2f

        val doc = PdfDocument()
        val dtFmt = SimpleDateFormat("dd.MM.yyyy HH:mm", Locale.GERMANY)
        val rowFmt = SimpleDateFormat("dd.MM.yy HH:mm", Locale.GERMANY)

        val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(15, 23, 42)
            textSize = 18f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }
        val subtitlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(71, 85, 105)
            textSize = 10f
        }
        val sectionPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(14, 116, 144)
            textSize = 12f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }
        val bodyPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(30, 41, 59)
            textSize = 9.5f
        }
        val boldBodyPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(15, 23, 42)
            textSize = 9.5f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }
        val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(203, 213, 225)
            style = Paint.Style.STROKE
            strokeWidth = 1f
        }
        val cardBgPaint = Paint().apply {
            color = Color.rgb(241, 245, 249)
            style = Paint.Style.FILL
        }

        var pageNum = 1
        var page = doc.startPage(PdfDocument.PageInfo.Builder(pageWidth, pageHeight, pageNum).create())
        var canvas = page.canvas
        var y = margin + 12f

        // Header
        canvas.drawText("LibreGlance – Glukose-Analysebericht", margin, y, titlePaint)
        y += 16f
        canvas.drawText(
            "Person: $personLabel   ·   Zeitraum: $rangeLabel   ·   Erstellt: ${dtFmt.format(Date())}",
            margin,
            y,
            subtitlePaint
        )
        if (profile != null) {
            y += 12f
            val notesPart = if (profile.therapyNotes.isNotBlank()) "   ·   Notiz: ${profile.therapyNotes}" else ""
            canvas.drawText(
                "Profil-Kriterien: ${profile.preset.labelDe} (${unit.formatValue(profile.lowMgDl)}–${unit.formatValue(profile.highMgDl)} ${unit.label}, Ziel-TIR ≥ ${profile.targetTirPercent}%)$notesPart",
                margin,
                y,
                subtitlePaint
            )
        }
        y += 10f
        canvas.drawLine(margin, y, pageWidth - margin, y, borderPaint)
        y += 18f

        // Summary stats card
        if (stats != null) {
            canvas.drawText("Zusammenfassung (${stats.count} Messwerte)", margin, y, sectionPaint)
            y += 8f
            val boxTop = y
            val boxHeight = 56f
            canvas.drawRoundRect(margin, boxTop, pageWidth - margin, boxTop + boxHeight, 6f, 6f, cardBgPaint)
            canvas.drawRoundRect(margin, boxTop, pageWidth - margin, boxTop + boxHeight, 6f, 6f, borderPaint)

            val avgFormatted = unit.formatValue(stats.averageMgDl.roundToInt())
            val minFormatted = unit.formatValue(stats.minMgDl)
            val maxFormatted = unit.formatValue(stats.maxMgDl)
            val sdFormatted = if (unit == GlucoseUnit.MG_DL) {
                "${stats.stdDevMgDl.roundToInt()} mg/dL"
            } else {
                String.format(Locale.US, "%.1f mmol/L", stats.stdDevMgDl / 18.0182)
            }
            canvas.drawText(
                "Durchschnitt: $avgFormatted ${unit.label}   ·   GMI (gesch. HbA1c): ${String.format(Locale.US, "%.1f", stats.gmiPercent)}%   ·   SD: $sdFormatted",
                margin + 10f,
                boxTop + 18f,
                boldBodyPaint
            )
            canvas.drawText(
                "Min / Max: $minFormatted / $maxFormatted ${unit.label}   ·   Von: ${dtFmt.format(Date(stats.firstTimestampMs))}   Bis: ${dtFmt.format(Date(stats.lastTimestampMs))}",
                margin + 10f,
                boxTop + 34f,
                bodyPaint
            )
            canvas.drawText(
                "Zielbereich (${unit.formatValue(thresholds.lowMgDl)}–${unit.formatValue(thresholds.highMgDl)}): ${stats.inRangePct.roundToInt()}%   ·   Niedrig: ${(stats.lowPct + stats.veryLowPct).roundToInt()}%   ·   Hoch: ${(stats.highPct + stats.veryHighPct).roundToInt()}%",
                margin + 10f,
                boxTop + 49f,
                bodyPaint
            )
            y = boxTop + boxHeight + 18f
        }

        // Vector Glucose Trend Chart on Page 1
        if (sortedAsc.isNotEmpty()) {
            canvas.drawText("Verlaufskurve", margin, y, sectionPaint)
            y += 8f
            val chartTop = y
            val chartHeight = 140f
            drawPdfChart(canvas, sortedAsc, thresholds, unit, margin, chartTop, contentWidth, chartHeight)
            y = chartTop + chartHeight + 18f
        }

        // Optional Diary Summary (Meals, Drinks, Activities, Sleep)
        if (events.isNotEmpty()) {
            canvas.drawText("Tagebuch: Mahlzeiten, Getränke, Aktivitäten & Schlaf (${events.size})", margin, y, sectionPaint)
            y += 10f
            for (ev in events.sortedByDescending { it.timestampMs }.take(12)) {
                if (y + 14f > pageHeight - 55f) break
                val line = "${rowFmt.format(Date(ev.timestampMs))}  ·  ${ev.template.labelDe}  ·  " +
                    listOfNotNull(
                        ev.amountValue.takeIf { it > 0 }?.let { "$it" },
                        ev.note.takeIf { it.isNotBlank() },
                        "(${ev.source})"
                    ).joinToString(" · ")
                canvas.drawText(line.take(98), margin + 4f, y + 9f, bodyPaint)
                y += 13f
            }
            y += 8f
        }

        // Table Header helper
        fun drawTableHeader(c: Canvas, topY: Float): Float {
            c.drawRect(margin, topY, pageWidth - margin, topY + 18f, cardBgPaint)
            c.drawRect(margin, topY, pageWidth - margin, topY + 18f, borderPaint)
            c.drawText("Datum / Uhrzeit", margin + 6f, topY + 13f, boldBodyPaint)
            c.drawText("Person", margin + 125f, topY + 13f, boldBodyPaint)
            c.drawText("Wert (${unit.label})", margin + 260f, topY + 13f, boldBodyPaint)
            c.drawText("Trend", margin + 350f, topY + 13f, boldBodyPaint)
            c.drawText("Delta", margin + 445f, topY + 13f, boldBodyPaint)
            return topY + 18f
        }

        fun drawFooter(c: Canvas, pNum: Int) {
            c.drawText(
                "LibreGlance Analyse-Export · Seite $pNum",
                margin,
                pageHeight - 20f,
                subtitlePaint
            )
        }

        canvas.drawText("Messwert-Protokoll (neueste zuerst)", margin, y, sectionPaint)
        y += 8f
        y = drawTableHeader(canvas, y)

        val rowHeight = 15f
        val maxY = pageHeight - 40f

        for (entry in sortedDesc) {
            if (y + rowHeight > maxY) {
                drawFooter(canvas, pageNum)
                doc.finishPage(page)
                pageNum++
                page = doc.startPage(PdfDocument.PageInfo.Builder(pageWidth, pageHeight, pageNum).create())
                canvas = page.canvas
                y = margin + 12f
                y = drawTableHeader(canvas, y)
            }
            val valPaint = Paint(boldBodyPaint).apply {
                color = when {
                    entry.mgDl <= thresholds.veryLowMgDl || entry.mgDl >= thresholds.veryHighMgDl -> Color.rgb(220, 38, 38)
                    entry.mgDl <= thresholds.lowMgDl || entry.mgDl >= thresholds.highMgDl -> Color.rgb(217, 119, 6)
                    else -> Color.rgb(22, 163, 74)
                }
            }
            canvas.drawText(rowFmt.format(Date(entry.timestampMs)), margin + 6f, y + 11f, bodyPaint)
            canvas.drawText(entry.patientName.take(22), margin + 125f, y + 11f, bodyPaint)
            canvas.drawText(unit.formatValue(entry.mgDl), margin + 260f, y + 11f, valPaint)
            val t = entry.trend()
            canvas.drawText(if (t == TrendArrow.UNKNOWN) "-" else "${t.symbol} ${t.labelDe}", margin + 350f, y + 11f, bodyPaint)
            canvas.drawText(unit.formatDelta(entry.deltaMgDl), margin + 445f, y + 11f, bodyPaint)
            canvas.drawLine(margin, y + rowHeight, pageWidth - margin, y + rowHeight, borderPaint)
            y += rowHeight
        }

        drawFooter(canvas, pageNum)
        doc.finishPage(page)
        doc.writeTo(outputStream)
        doc.close()
    }

    private fun drawPdfChart(
        canvas: Canvas,
        entries: List<GlucoseLogEntry>,
        thresholds: AlarmThresholds,
        unit: GlucoseUnit,
        left: Float,
        top: Float,
        width: Float,
        height: Float
    ) {
        val padL = 34f
        val padB = 18f
        val plotL = left + padL
        val plotR = left + width - 8f
        val plotW = plotR - plotL
        val plotT = top + 6f
        val plotB = top + height - padB
        val plotH = plotB - plotT

        val bg = Paint().apply {
            color = Color.rgb(248, 250, 252)
            style = Paint.Style.FILL
        }
        val boxBorder = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(203, 213, 225)
            style = Paint.Style.STROKE
            strokeWidth = 1f
        }
        canvas.drawRect(left, top, left + width, top + height, bg)
        canvas.drawRect(left, top, left + width, top + height, boxBorder)

        val startMs = entries.first().timestampMs
        val endMs = entries.last().timestampMs.coerceAtLeast(startMs + 60_000L)
        val spanMs = (endMs - startMs).toFloat()
        val minV = kotlin.math.min(50f, entries.minOf { it.mgDl }.toFloat() - 5f)
        val maxV = kotlin.math.max(250f, entries.maxOf { it.mgDl }.toFloat() + 5f)

        fun yFor(v: Float): Float {
            val r = ((v - minV) / (maxV - minV)).coerceIn(0f, 1f)
            return plotT + plotH * (1f - r)
        }

        fun xFor(ts: Long): Float {
            val r = ((ts - startMs).toFloat() / spanMs).coerceIn(0f, 1f)
            return plotL + plotW * r
        }

        // Target zone shading
        val yHigh = yFor(thresholds.highMgDl.toFloat())
        val yLow = yFor(thresholds.lowMgDl.toFloat())
        val zonePaint = Paint().apply {
            color = Color.argb(38, 34, 197, 94)
            style = Paint.Style.FILL
        }
        canvas.drawRect(plotL, yHigh, plotR, yLow, zonePaint)

        // Y-axis ticks (50, 100 dashed, 180, 250)
        val axisText = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(100, 116, 139)
            textSize = 7.5f
            textAlign = Paint.Align.RIGHT
        }
        val gridPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(203, 213, 225)
            strokeWidth = 0.8f
        }
        val dashPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(14, 116, 144)
            strokeWidth = 1.2f
            style = Paint.Style.STROKE
            pathEffect = DashPathEffect(floatArrayOf(5f, 4f), 0f)
        }
        for (tick in listOf(50, 100, 180, 250)) {
            val ty = yFor(tick.toFloat())
            if (tick == 100) {
                canvas.drawLine(plotL, ty, plotR, ty, dashPaint)
            } else {
                canvas.drawLine(plotL, ty, plotR, ty, gridPaint)
            }
            canvas.drawText(unit.formatValue(tick), plotL - 4f, ty + 3f, axisText)
        }

        val path = Path()
        var prevTs = Long.MIN_VALUE
        entries.forEachIndexed { idx, e ->
            val x = xFor(e.timestampMs)
            val y = yFor(e.mgDl.toFloat())
            if (idx == 0 || (e.timestampMs - prevTs) > ChartTimeScale.GAP_BREAK_MS) {
                path.moveTo(x, y)
            } else {
                path.lineTo(x, y)
            }
            prevTs = e.timestampMs
        }
        val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(2, 132, 199)
            style = Paint.Style.STROKE
            strokeWidth = 1.8f
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
        }
        canvas.drawPath(path, linePaint)

        val fmt = SimpleDateFormat("dd.MM. HH:mm", Locale.GERMANY)
        val timePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(100, 116, 139)
            textSize = 7.5f
        }
        timePaint.textAlign = Paint.Align.LEFT
        canvas.drawText(fmt.format(Date(startMs)), plotL, top + height - 4f, timePaint)
        timePaint.textAlign = Paint.Align.RIGHT
        canvas.drawText(fmt.format(Date(endMs)), plotR, top + height - 4f, timePaint)
    }

    companion object {
        const val LOG_FILE_NAME = "glucose_log.csv"
        const val EVENTS_FILE_NAME = "events_log.csv"
    }
}
