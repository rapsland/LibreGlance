package com.libreglance.app.data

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
import com.libreglance.app.model.ChartTimeScale
import com.libreglance.app.model.GlucoseUnit
import com.libreglance.app.model.PersonProfile
import com.libreglance.app.model.TrendArrow
import java.io.OutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Generates a structured, multi-page clinical A4 PDF report ("Arztbericht")
 * with executive medical summary, 5-zone TIR breakdown, hypo/hyper episode analysis,
 * vector trend & AGP charts, time-of-day & daily tables, diary correlations, and reading log.
 */
object PdfReportGenerator {

    private const val PAGE_WIDTH = 595 // A4 at 72 dpi
    private const val PAGE_HEIGHT = 842
    private const val MARGIN = 34f
    private const val CONTENT_WIDTH = PAGE_WIDTH - MARGIN * 2f
    private const val FOOTER_Y = PAGE_HEIGHT - 18f
    private const val MAX_CONTENT_Y = PAGE_HEIGHT - 42f
    private const val MAX_LOG_ROWS = 1500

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
        val medical = MedicalAnalysisEngine.analyze(
            entries = sortedAsc,
            thresholds = thresholds,
            unit = unit,
            profile = profile,
            events = events
        )

        val doc = PdfDocument()
        val dtFmt = SimpleDateFormat("dd.MM.yyyy HH:mm", Locale.GERMANY)
        val rowFmt = SimpleDateFormat("dd.MM.yy HH:mm", Locale.GERMANY)
        val shortDtFmt = SimpleDateFormat("dd.MM. HH:mm", Locale.GERMANY)

        // Paints
        val headerBgPaint = Paint().apply {
            color = Color.rgb(15, 23, 42)
            style = Paint.Style.FILL
        }
        val accentBarPaint = Paint().apply {
            color = Color.rgb(14, 165, 233)
            style = Paint.Style.FILL
        }
        val headerTitlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = 16.5f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }
        val headerSubPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(203, 213, 225)
            textSize = 8.8f
        }
        val sectionPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(14, 116, 144)
            textSize = 11.5f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }
        val bodyPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(30, 41, 59)
            textSize = 8.8f
        }
        val boldBodyPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(15, 23, 42)
            textSize = 8.8f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }
        val smallMutedPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(100, 116, 139)
            textSize = 7.6f
        }
        val kpiValuePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(15, 23, 42)
            textSize = 13.5f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }
        val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(203, 213, 225)
            style = Paint.Style.STROKE
            strokeWidth = 0.9f
        }
        val cardBgPaint = Paint().apply {
            color = Color.rgb(248, 250, 252)
            style = Paint.Style.FILL
        }
        val tableHeaderBgPaint = Paint().apply {
            color = Color.rgb(226, 232, 240)
            style = Paint.Style.FILL
        }

        var pageNum = 1
        var page = doc.startPage(PdfDocument.PageInfo.Builder(PAGE_WIDTH, PAGE_HEIGHT, pageNum).create())
        var canvas = page.canvas
        var y = MARGIN

        fun drawFooter(c: Canvas, pNum: Int) {
            c.drawLine(MARGIN, FOOTER_Y - 12f, PAGE_WIDTH - MARGIN, FOOTER_Y - 12f, borderPaint)
            c.drawText(
                "LibreGlance Medizinischer Analysebericht · Kein Ersatz für ärztliche Diagnose",
                MARGIN,
                FOOTER_Y,
                smallMutedPaint
            )
            val pageStr = "Seite $pNum"
            val rightPaint = Paint(smallMutedPaint).apply { textAlign = Paint.Align.RIGHT }
            c.drawText(pageStr, PAGE_WIDTH - MARGIN, FOOTER_Y, rightPaint)
        }

        fun startNewPage() {
            drawFooter(canvas, pageNum)
            doc.finishPage(page)
            pageNum++
            page = doc.startPage(PdfDocument.PageInfo.Builder(PAGE_WIDTH, PAGE_HEIGHT, pageNum).create())
            canvas = page.canvas
            y = MARGIN + 8f
        }

        fun ensureSpace(neededHeight: Float) {
            if (y + neededHeight > MAX_CONTENT_Y) {
                startNewPage()
            }
        }

        // =========================================================================
        // PAGE 1: HEADER & EXECUTIVE MEDICAL SUMMARY
        // =========================================================================
        val headerHeight = if (profile != null) 70f else 56f
        canvas.drawRoundRect(MARGIN, y, PAGE_WIDTH - MARGIN, y + headerHeight, 8f, 8f, headerBgPaint)
        canvas.drawRoundRect(MARGIN, y, MARGIN + 5f, y + headerHeight, 3f, 3f, accentBarPaint)

        canvas.drawText("LibreGlance – Medizinischer Glukose-Analysebericht", MARGIN + 14f, y + 21f, headerTitlePaint)
        val spanInfo = if (medical != null) {
            "${medical.activeDays} Tag(e) · ${medical.stats.count} Messwerte · Abdeckung ~${medical.sensorCoveragePct.roundToInt()}%"
        } else {
            "${entries.size} Messwerte"
        }
        canvas.drawText(
            "Patient/Profil: $personLabel   ·   Zeitraum: $rangeLabel   ·   Erstellt: ${dtFmt.format(Date())}",
            MARGIN + 14f,
            y + 38f,
            headerSubPaint
        )
        canvas.drawText(
            "Datenbasis: $spanInfo",
            MARGIN + 14f,
            y + 51f,
            headerSubPaint
        )
        if (profile != null) {
            val notesPart = if (profile.therapyNotes.isNotBlank()) " · Notiz: ${profile.therapyNotes.take(55)}" else ""
            canvas.drawText(
                "Kriterien: ${profile.preset.labelDe} (${unit.formatValue(profile.lowMgDl)}–${unit.formatValue(profile.highMgDl)} ${unit.label}, Ziel-TIR ≥ ${profile.targetTirPercent}%)$notesPart",
                MARGIN + 14f,
                y + 63f,
                headerSubPaint
            )
        }
        y += headerHeight + 12f

        if (medical != null) {
            val stats = medical.stats

            // Overall Clinical Grade Banner
            val gradeColor = when {
                stats.veryLowPct >= 1.0 || medical.tbrTotalPct >= 4.0 -> Color.rgb(220, 38, 38)
                stats.inRangePct >= medical.targetTirPercent && stats.cvPercent <= 36.0 -> Color.rgb(22, 163, 74)
                else -> Color.rgb(217, 119, 6)
            }
            val gradeBg = Paint().apply {
                color = Color.argb(24, Color.red(gradeColor), Color.green(gradeColor), Color.blue(gradeColor))
                style = Paint.Style.FILL
            }
            val gradeBorder = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = gradeColor
                style = Paint.Style.STROKE
                strokeWidth = 1f
            }
            val gradeText = Paint(boldBodyPaint).apply {
                color = gradeColor
                textSize = 9.5f
            }
            canvas.drawRoundRect(MARGIN, y, PAGE_WIDTH - MARGIN, y + 24f, 6f, 6f, gradeBg)
            canvas.drawRoundRect(MARGIN, y, PAGE_WIDTH - MARGIN, y + 24f, 6f, 6f, gradeBorder)
            canvas.drawText("Klinische Gesamteinschätzung: ${medical.overallGradeDe}", MARGIN + 10f, y + 15.5f, gradeText)
            y += 32f

            // 5 KPI Cards Row
            val kpiGap = 6f
            val kpiW = (CONTENT_WIDTH - kpiGap * 4f) / 5f
            val kpiH = 54f
            val avgStr = unit.formatValue(stats.averageMgDl.roundToInt())
            val medianStr = unit.formatValue(medical.medianMgDl)
            val sdStr = if (unit == GlucoseUnit.MG_DL) {
                "${stats.stdDevMgDl.roundToInt()} mg/dL"
            } else {
                String.format(Locale.US, "%.1f mmol/L", stats.stdDevMgDl / 18.0182)
            }

            data class KpiCard(val label: String, val value: String, val sub: String, val accent: Int)
            val kpis = listOf(
                KpiCard(
                    "Ø Glukose",
                    "$avgStr ${unit.label}",
                    "Median $medianStr",
                    Color.rgb(2, 132, 199)
                ),
                KpiCard(
                    "GMI (gesch. HbA1c)",
                    "${String.format(Locale.GERMANY, "%.1f", stats.gmiPercent)}%",
                    "Bergenstal-Formel",
                    Color.rgb(14, 116, 144)
                ),
                KpiCard(
                    "Zielbereich (TIR)",
                    "${stats.inRangePct.roundToInt()}%",
                    "Ziel ≥ ${medical.targetTirPercent}%",
                    if (stats.inRangePct >= medical.targetTirPercent) Color.rgb(22, 163, 74) else Color.rgb(217, 119, 6)
                ),
                KpiCard(
                    "Variabilität (%CV)",
                    "${String.format(Locale.GERMANY, "%.1f", stats.cvPercent)}%",
                    "SD $sdStr",
                    if (stats.cvPercent <= 36.0) Color.rgb(22, 163, 74) else Color.rgb(217, 119, 6)
                ),
                KpiCard(
                    "Min / Max",
                    "${unit.formatValue(stats.minMgDl)}–${unit.formatValue(stats.maxMgDl)}",
                    "IQR ${unit.formatValue(medical.p25MgDl)}–${unit.formatValue(medical.p75MgDl)}",
                    Color.rgb(51, 65, 85)
                )
            )
            kpis.forEachIndexed { idx, k ->
                val x = MARGIN + idx * (kpiW + kpiGap)
                canvas.drawRoundRect(x, y, x + kpiW, y + kpiH, 6f, 6f, cardBgPaint)
                canvas.drawRoundRect(x, y, x + kpiW, y + kpiH, 6f, 6f, borderPaint)
                canvas.drawText(k.label, x + 7f, y + 13f, smallMutedPaint)
                val valP = Paint(kpiValuePaint).apply {
                    color = k.accent
                    textSize = if (k.value.length > 9) 11.2f else 13f
                }
                canvas.drawText(k.value, x + 7f, y + 32f, valP)
                canvas.drawText(k.sub, x + 7f, y + 46f, smallMutedPaint)
            }
            y += kpiH + 14f

            // 5-Zone Clinical CGM Distribution (ATTD Consensus)
            canvas.drawText("Zeitverteilung nach klinischen Bereichen (5-Zonen-Modell)", MARGIN, y, sectionPaint)
            y += 7f
            val barH = 18f
            val zones = listOf(
                Triple("Stark niedrig (≤${unit.formatValue(thresholds.veryLowMgDl)})", stats.veryLowPct, Color.rgb(185, 28, 28)),
                Triple("Niedrig", stats.lowPct, Color.rgb(239, 68, 68)),
                Triple("Zielbereich (${unit.formatValue(thresholds.lowMgDl)}–${unit.formatValue(thresholds.highMgDl)})", stats.inRangePct, Color.rgb(22, 163, 74)),
                Triple("Hoch", stats.highPct, Color.rgb(245, 158, 11)),
                Triple("Stark hoch (≥${unit.formatValue(thresholds.veryHighMgDl)})", stats.veryHighPct, Color.rgb(220, 38, 38))
            )
            var barX = MARGIN
            for ((_, pct, col) in zones) {
                val segW = (CONTENT_WIDTH * (pct / 100.0)).toFloat()
                if (segW > 0.5f) {
                    canvas.drawRect(barX, y, barX + segW, y + barH, Paint().apply {
                        color = col
                        style = Paint.Style.FILL
                    })
                    barX += segW
                }
            }
            canvas.drawRect(MARGIN, y, PAGE_WIDTH - MARGIN, y + barH, borderPaint)
            y += barH + 7f

            // 5-Zone Benchmark Row
            val benchmarks = listOf("< 1%", "< 4% ges.", "≥ ${medical.targetTirPercent}%", "< 25% ges.", "< 5%")
            val zColW = CONTENT_WIDTH / 5f
            zones.forEachIndexed { idx, (label, pct, col) ->
                val zx = MARGIN + idx * zColW
                canvas.drawCircle(zx + 4f, y + 5f, 3.5f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = col })
                val pctStr = String.format(Locale.GERMANY, "%.1f%%", pct)
                canvas.drawText(pctStr, zx + 11f, y + 8f, boldBodyPaint)
                canvas.drawText(label.take(18), zx + 2f, y + 18f, smallMutedPaint)
                canvas.drawText("Ziel: ${benchmarks[idx]}", zx + 2f, y + 27f, smallMutedPaint)
            }
            y += 38f

            // Hypo & Hyper Episodes Summary Box
            canvas.drawText("Hypo- & Hyperglykämie-Episoden", MARGIN, y, sectionPaint)
            y += 7f
            val epBoxH = 48f
            canvas.drawRoundRect(MARGIN, y, PAGE_WIDTH - MARGIN, y + epBoxH, 6f, 6f, cardBgPaint)
            canvas.drawRoundRect(MARGIN, y, PAGE_WIDTH - MARGIN, y + epBoxH, 6f, 6f, borderPaint)

            val hypoAvgDur = if (medical.hypoEpisodes.isNotEmpty()) {
                "${medical.hypoEpisodes.map { it.durationMinutes }.average().roundToInt()} Min"
            } else "-"
            val hyperAvgDur = if (medical.hyperEpisodes.isNotEmpty()) {
                "${medical.hyperEpisodes.map { it.durationMinutes }.average().roundToInt()} Min"
            } else "-"

            canvas.drawText(
                "Hypoglykämien (≤ ${unit.formatValue(thresholds.lowMgDl)}): ${medical.hypoEpisodes.size} Episode(n) · Stark niedrig: ${medical.severeHypoCount} · Nachts (00–06): ${medical.nocturnalHypoCount} · Ø Dauer: $hypoAvgDur",
                MARGIN + 10f,
                y + 15f,
                bodyPaint
            )
            canvas.drawText(
                "Hyperglykämien (≥ ${unit.formatValue(thresholds.highMgDl)}): ${medical.hyperEpisodes.size} Episode(n) · Stark hoch: ${medical.severeHyperCount} · Ø Dauer: $hyperAvgDur",
                MARGIN + 10f,
                y + 29f,
                bodyPaint
            )
            canvas.drawText(
                "Tiefstwert: ${unit.formatValue(stats.minMgDl)} ${unit.label} (${shortDtFmt.format(Date(medical.minTimestampMs))})   ·   Höchstwert: ${unit.formatValue(stats.maxMgDl)} ${unit.label} (${shortDtFmt.format(Date(medical.maxTimestampMs))})",
                MARGIN + 10f,
                y + 42f,
                boldBodyPaint
            )
            y += epBoxH + 14f

            // Detailed Medical Findings & Clinical Assessment
            canvas.drawText("Medizinische Analyse & Auffälligkeiten", MARGIN, y, sectionPaint)
            y += 9f

            for (finding in medical.findings) {
                val wrappedDetail = wrapText(finding.detail, bodyPaint, CONTENT_WIDTH - 24f)
                val itemHeight = 14f + wrappedDetail.size * 11f + 8f
                ensureSpace(itemHeight)

                val badgeColor = when (finding.severity) {
                    ClinicalSeverity.OK -> Color.rgb(22, 163, 74)
                    ClinicalSeverity.NOTICE -> Color.rgb(217, 119, 6)
                    ClinicalSeverity.WARNING -> Color.rgb(220, 38, 38)
                }
                val severityTag = when (finding.severity) {
                    ClinicalSeverity.OK -> "OK"
                    ClinicalSeverity.NOTICE -> "HINWEIS"
                    ClinicalSeverity.WARNING -> "ACHTUNG"
                }

                canvas.drawRoundRect(MARGIN, y, PAGE_WIDTH - MARGIN, y + itemHeight - 4f, 5f, 5f, cardBgPaint)
                canvas.drawRoundRect(MARGIN, y, MARGIN + 3.5f, y + itemHeight - 4f, 2f, 2f, Paint().apply {
                    color = badgeColor
                    style = Paint.Style.FILL
                })

                val tagPaint = Paint(boldBodyPaint).apply {
                    color = badgeColor
                    textSize = 8.0f
                }
                canvas.drawText("[$severityTag]  ${finding.title}", MARGIN + 10f, y + 12f, tagPaint)
                var dy = y + 23f
                for (line in wrappedDetail) {
                    canvas.drawText(line, MARGIN + 10f, dy, bodyPaint)
                    dy += 11f
                }
                y += itemHeight
            }
        }

        // =========================================================================
        // PAGE 2+: CHARTS, TIME-OF-DAY, DAILY SUMMARY & DIARY CORRELATIONS
        // =========================================================================
        if (sortedAsc.isNotEmpty()) {
            ensureSpace(160f)
            y += 6f
            canvas.drawText("Glukose-Verlaufskurve ($rangeLabel)", MARGIN, y, sectionPaint)
            y += 7f
            val chartHeight = 136f
            drawPdfChart(canvas, sortedAsc, thresholds, unit, MARGIN, y, CONTENT_WIDTH, chartHeight)
            y += chartHeight + 14f
        }

        val agpBuckets = if (medical != null && (medical.stats.lastTimestampMs - medical.stats.firstTimestampMs) >= 24L * 3_600_000L) {
            GlucoseLogAnalytics.computeAgpProfile(sortedAsc)
        } else {
            emptyList()
        }
        if (agpBuckets.size >= 8) {
            ensureSpace(150f)
            canvas.drawText("AGP-Tagesprofil (00–24 Uhr · Median, 25–75% & 5–95% Perzentilband)", MARGIN, y, sectionPaint)
            y += 7f
            val agpHeight = 128f
            drawPdfAgpChart(canvas, agpBuckets, thresholds, unit, MARGIN, y, CONTENT_WIDTH, agpHeight)
            y += agpHeight + 14f
        }

        // 4-Phase Time-of-Day Breakdown Table
        if (medical != null && medical.phases.isNotEmpty()) {
            val tableH = 20f + 18f + medical.phases.size * 16f + 10f
            ensureSpace(tableH)
            canvas.drawText("Tagesphasen-Analyse (4-Phasen-Muster)", MARGIN, y, sectionPaint)
            y += 7f

            canvas.drawRect(MARGIN, y, PAGE_WIDTH - MARGIN, y + 17f, tableHeaderBgPaint)
            canvas.drawRect(MARGIN, y, PAGE_WIDTH - MARGIN, y + 17f, borderPaint)
            canvas.drawText("Tagesphase", MARGIN + 6f, y + 12f, boldBodyPaint)
            canvas.drawText("Werte", MARGIN + 135f, y + 12f, boldBodyPaint)
            canvas.drawText("Ø (${unit.label})", MARGIN + 190f, y + 12f, boldBodyPaint)
            canvas.drawText("TIR %", MARGIN + 265f, y + 12f, boldBodyPaint)
            canvas.drawText("Niedrig %", MARGIN + 325f, y + 12f, boldBodyPaint)
            canvas.drawText("Hoch %", MARGIN + 395f, y + 12f, boldBodyPaint)
            canvas.drawText("Min – Max", MARGIN + 455f, y + 12f, boldBodyPaint)
            y += 17f

            for (ph in medical.phases) {
                canvas.drawText(ph.labelDe, MARGIN + 6f, y + 11.5f, bodyPaint)
                canvas.drawText("${ph.count}", MARGIN + 135f, y + 11.5f, bodyPaint)
                canvas.drawText(unit.formatValue(ph.averageMgDl.roundToInt()), MARGIN + 190f, y + 11.5f, boldBodyPaint)
                val tirPaint = Paint(boldBodyPaint).apply {
                    color = if (ph.inRangePct >= medical.targetTirPercent) Color.rgb(22, 163, 74) else Color.rgb(217, 119, 6)
                }
                canvas.drawText("${ph.inRangePct.roundToInt()}%", MARGIN + 265f, y + 11.5f, tirPaint)
                canvas.drawText("${String.format(Locale.GERMANY, "%.1f", ph.belowRangePct)}%", MARGIN + 325f, y + 11.5f, bodyPaint)
                canvas.drawText("${String.format(Locale.GERMANY, "%.1f", ph.aboveRangePct)}%", MARGIN + 395f, y + 11.5f, bodyPaint)
                canvas.drawText("${unit.formatValue(ph.minMgDl)} – ${unit.formatValue(ph.maxMgDl)}", MARGIN + 455f, y + 11.5f, bodyPaint)
                canvas.drawLine(MARGIN, y + 16f, PAGE_WIDTH - MARGIN, y + 16f, borderPaint)
                y += 16f
            }
            y += 12f
        }

        // Daily Summary Table (for multi-day reports)
        if (medical != null && medical.dailySummaries.size >= 2) {
            val daysToShow = medical.dailySummaries.take(31)
            ensureSpace(54f)
            canvas.drawText("Tagesübersicht (${daysToShow.size} Kalendertage)", MARGIN, y, sectionPaint)
            y += 7f

            fun drawDailyHeader(c: Canvas, topY: Float): Float {
                c.drawRect(MARGIN, topY, PAGE_WIDTH - MARGIN, topY + 17f, tableHeaderBgPaint)
                c.drawRect(MARGIN, topY, PAGE_WIDTH - MARGIN, topY + 17f, borderPaint)
                c.drawText("Datum", MARGIN + 6f, topY + 12f, boldBodyPaint)
                c.drawText("Werte", MARGIN + 95f, topY + 12f, boldBodyPaint)
                c.drawText("Ø (${unit.label})", MARGIN + 145f, topY + 12f, boldBodyPaint)
                c.drawText("TIR %", MARGIN + 215f, topY + 12f, boldBodyPaint)
                c.drawText("Niedrig", MARGIN + 270f, topY + 12f, boldBodyPaint)
                c.drawText("Hoch", MARGIN + 330f, topY + 12f, boldBodyPaint)
                c.drawText("%CV", MARGIN + 385f, topY + 12f, boldBodyPaint)
                c.drawText("Min – Max", MARGIN + 445f, topY + 12f, boldBodyPaint)
                return topY + 17f
            }

            y = drawDailyHeader(canvas, y)
            for (d in daysToShow) {
                if (y + 15f > MAX_CONTENT_Y) {
                    startNewPage()
                    y = drawDailyHeader(canvas, y)
                }
                canvas.drawText(d.dateLabel, MARGIN + 6f, y + 11f, bodyPaint)
                canvas.drawText("${d.count}", MARGIN + 95f, y + 11f, bodyPaint)
                canvas.drawText(unit.formatValue(d.averageMgDl.roundToInt()), MARGIN + 145f, y + 11f, boldBodyPaint)
                val tirP = Paint(boldBodyPaint).apply {
                    color = if (d.inRangePct >= medical.targetTirPercent) Color.rgb(22, 163, 74) else Color.rgb(217, 119, 6)
                }
                canvas.drawText("${d.inRangePct.roundToInt()}%", MARGIN + 215f, y + 11f, tirP)
                canvas.drawText("${d.lowPct.roundToInt()}%", MARGIN + 270f, y + 11f, bodyPaint)
                canvas.drawText("${d.highPct.roundToInt()}%", MARGIN + 330f, y + 11f, bodyPaint)
                canvas.drawText("${d.cvPercent.roundToInt()}%", MARGIN + 385f, y + 11f, bodyPaint)
                canvas.drawText("${unit.formatValue(d.minMgDl)} – ${unit.formatValue(d.maxMgDl)}", MARGIN + 445f, y + 11f, bodyPaint)
                canvas.drawLine(MARGIN, y + 15f, PAGE_WIDTH - MARGIN, y + 15f, borderPaint)
                y += 15f
            }
            y += 12f
        }

        // Diary & Therapy Correlation Section
        if (events.isNotEmpty()) {
            ensureSpace(55f)
            canvas.drawText("Tagebuch & Therapie-Korrelation (${events.size} Einträge)", MARGIN, y, sectionPaint)
            y += 8f

            if (medical != null && medical.eventSummaries.isNotEmpty()) {
                val summaryLine = medical.eventSummaries.joinToString("   ·   ") { es ->
                    val deltaPart = es.avgDeltaMgDl?.let { " (Ø Δ ${unit.formatDelta(it)})" }.orEmpty()
                    "${es.labelDe}: ${es.count}x$deltaPart"
                }
                for (line in wrapText(summaryLine, boldBodyPaint, CONTENT_WIDTH - 8f)) {
                    ensureSpace(13f)
                    canvas.drawText(line, MARGIN + 4f, y + 9f, boldBodyPaint)
                    y += 12f
                }
                y += 4f
            }

            for (ev in events.sortedByDescending { it.timestampMs }.take(20)) {
                ensureSpace(14f)
                val impact = GlucoseLogAnalytics.computeEventGlucoseImpact(ev, sortedAsc)
                val impactPart = impact?.let {
                    " → ${unit.formatValue(it.startMgDl)}→${unit.formatValue(it.peakOrEndMgDl)} (Δ ${unit.formatDelta(it.deltaMgDl)})"
                }.orEmpty()
                val amountPart = ev.amountValue.takeIf { it > 0 }?.let { v ->
                    if (ev.template.category == CareEventCategory.INSULIN) "$v IE" else "$v"
                }
                val line = "${rowFmt.format(Date(ev.timestampMs))} · ${ev.template.labelDe}" +
                    listOfNotNull(amountPart, ev.note.takeIf { it.isNotBlank() }).joinToString(" · ")
                        .let { if (it.isNotBlank()) " ($it)" else "" } +
                    impactPart
                canvas.drawText(line.take(102), MARGIN + 4f, y + 9f, bodyPaint)
                y += 12.5f
            }
            y += 10f
        }

        // =========================================================================
        // PROTOCOL TABLE: READINGS (NEWEST FIRST)
        // =========================================================================
        if (sortedDesc.isNotEmpty()) {
            ensureSpace(56f)
            val rowsToPrint = sortedDesc.take(MAX_LOG_ROWS)
            val truncatedNote = if (sortedDesc.size > MAX_LOG_ROWS) {
                " (neueste $MAX_LOG_ROWS von ${sortedDesc.size})"
            } else {
                " (${sortedDesc.size} Einträge)"
            }
            canvas.drawText("Messwert-Protokoll$truncatedNote", MARGIN, y, sectionPaint)
            y += 7f

            fun drawTableHeader(c: Canvas, topY: Float): Float {
                c.drawRect(MARGIN, topY, PAGE_WIDTH - MARGIN, topY + 17f, tableHeaderBgPaint)
                c.drawRect(MARGIN, topY, PAGE_WIDTH - MARGIN, topY + 17f, borderPaint)
                c.drawText("Datum / Uhrzeit", MARGIN + 6f, topY + 12f, boldBodyPaint)
                c.drawText("Person", MARGIN + 122f, topY + 12f, boldBodyPaint)
                c.drawText("Wert (${unit.label})", MARGIN + 258f, topY + 12f, boldBodyPaint)
                c.drawText("Trend", MARGIN + 348f, topY + 12f, boldBodyPaint)
                c.drawText("Delta", MARGIN + 450f, topY + 12f, boldBodyPaint)
                return topY + 17f
            }

            y = drawTableHeader(canvas, y)
            val rowHeight = 14.5f

            for (entry in rowsToPrint) {
                if (y + rowHeight > MAX_CONTENT_Y) {
                    startNewPage()
                    y = drawTableHeader(canvas, y)
                }
                val valPaint = Paint(boldBodyPaint).apply {
                    color = when {
                        entry.mgDl <= thresholds.veryLowMgDl || entry.mgDl >= thresholds.veryHighMgDl -> Color.rgb(220, 38, 38)
                        entry.mgDl <= thresholds.lowMgDl || entry.mgDl >= thresholds.highMgDl -> Color.rgb(217, 119, 6)
                        else -> Color.rgb(22, 163, 74)
                    }
                }
                canvas.drawText(rowFmt.format(Date(entry.timestampMs)), MARGIN + 6f, y + 10.5f, bodyPaint)
                canvas.drawText(entry.patientName.take(22), MARGIN + 122f, y + 10.5f, bodyPaint)
                canvas.drawText(unit.formatValue(entry.mgDl), MARGIN + 258f, y + 10.5f, valPaint)
                val t = entry.trend()
                canvas.drawText(if (t == TrendArrow.UNKNOWN) "-" else "${t.symbol} ${t.labelDe}", MARGIN + 348f, y + 10.5f, bodyPaint)
                canvas.drawText(unit.formatDelta(entry.deltaMgDl), MARGIN + 450f, y + 10.5f, bodyPaint)
                canvas.drawLine(MARGIN, y + rowHeight, PAGE_WIDTH - MARGIN, y + rowHeight, borderPaint)
                y += rowHeight
            }
        }

        drawFooter(canvas, pageNum)
        doc.finishPage(page)
        doc.writeTo(outputStream)
        doc.close()
    }

    private fun wrapText(text: String, paint: Paint, maxWidth: Float): List<String> {
        if (text.isBlank()) return emptyList()
        val words = text.split(Regex("\\s+"))
        val lines = ArrayList<String>()
        val current = StringBuilder()
        for (word in words) {
            val candidate = if (current.isEmpty()) word else "${current} $word"
            if (paint.measureText(candidate) <= maxWidth) {
                if (current.isNotEmpty()) current.append(' ')
                current.append(word)
            } else {
                if (current.isNotEmpty()) {
                    lines.add(current.toString())
                    current.clear()
                }
                current.append(word)
            }
        }
        if (current.isNotEmpty()) lines.add(current.toString())
        return lines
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
        val minV = min(50f, entries.minOf { it.mgDl }.toFloat() - 5f)
        val maxV = max(250f, entries.maxOf { it.mgDl }.toFloat() + 5f)

        fun yFor(v: Float): Float {
            val r = ((v - minV) / (maxV - minV)).coerceIn(0f, 1f)
            return plotT + plotH * (1f - r)
        }

        fun xFor(ts: Long): Float {
            val r = ((ts - startMs).toFloat() / spanMs).coerceIn(0f, 1f)
            return plotL + plotW * r
        }

        val yHigh = yFor(thresholds.highMgDl.toFloat())
        val yLow = yFor(thresholds.lowMgDl.toFloat())
        canvas.drawRect(plotL, yHigh, plotR, yLow, Paint().apply {
            color = Color.argb(38, 34, 197, 94)
            style = Paint.Style.FILL
        })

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
            strokeWidth = 1.1f
            style = Paint.Style.STROKE
            pathEffect = DashPathEffect(floatArrayOf(5f, 4f), 0f)
        }
        for (tick in listOf(50, 100, 180, 250)) {
            val ty = yFor(tick.toFloat())
            canvas.drawLine(plotL, ty, plotR, ty, if (tick == 100) dashPaint else gridPaint)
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
        canvas.drawPath(path, Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(2, 132, 199)
            style = Paint.Style.STROKE
            strokeWidth = 1.7f
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
        })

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

    private fun drawPdfAgpChart(
        canvas: Canvas,
        buckets: List<AgpBucket>,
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

        canvas.drawRect(left, top, left + width, top + height, Paint().apply {
            color = Color.rgb(248, 250, 252)
            style = Paint.Style.FILL
        })
        canvas.drawRect(left, top, left + width, top + height, Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(203, 213, 225)
            style = Paint.Style.STROKE
            strokeWidth = 1f
        })

        val minV = min(50f, buckets.minOf { it.p5 } - 10f)
        val maxV = max(250f, buckets.maxOf { it.p95 } + 10f)

        fun yFor(v: Float): Float {
            val r = ((v - minV) / (maxV - minV)).coerceIn(0f, 1f)
            return plotT + plotH * (1f - r)
        }

        fun xForMin(minOfDay: Int): Float {
            val r = (minOfDay / 1440f).coerceIn(0f, 1f)
            return plotL + plotW * r
        }

        val yHigh = yFor(thresholds.highMgDl.toFloat())
        val yLow = yFor(thresholds.lowMgDl.toFloat())
        canvas.drawRect(plotL, yHigh, plotR, yLow, Paint().apply {
            color = Color.argb(32, 34, 197, 94)
            style = Paint.Style.FILL
        })

        val outerPath = Path()
        buckets.forEachIndexed { idx, b ->
            val x = xForMin(b.minuteOfDay)
            val y = yFor(b.p95)
            if (idx == 0) outerPath.moveTo(x, y) else outerPath.lineTo(x, y)
        }
        for (idx in buckets.indices.reversed()) {
            val b = buckets[idx]
            outerPath.lineTo(xForMin(b.minuteOfDay), yFor(b.p5))
        }
        outerPath.close()
        canvas.drawPath(outerPath, Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(45, 2, 132, 199)
            style = Paint.Style.FILL
        })

        val innerPath = Path()
        buckets.forEachIndexed { idx, b ->
            val x = xForMin(b.minuteOfDay)
            val y = yFor(b.p75)
            if (idx == 0) innerPath.moveTo(x, y) else innerPath.lineTo(x, y)
        }
        for (idx in buckets.indices.reversed()) {
            val b = buckets[idx]
            innerPath.lineTo(xForMin(b.minuteOfDay), yFor(b.p25))
        }
        innerPath.close()
        canvas.drawPath(innerPath, Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(95, 2, 132, 199)
            style = Paint.Style.FILL
        })

        val medianPath = Path()
        buckets.forEachIndexed { idx, b ->
            val x = xForMin(b.minuteOfDay)
            val y = yFor(b.p50)
            if (idx == 0) medianPath.moveTo(x, y) else medianPath.lineTo(x, y)
        }
        canvas.drawPath(medianPath, Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(3, 105, 161)
            style = Paint.Style.STROKE
            strokeWidth = 2.0f
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
        })

        val axisText = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(100, 116, 139)
            textSize = 7.5f
            textAlign = Paint.Align.RIGHT
        }
        for (tick in listOf(50, 100, 180, 250)) {
            val ty = yFor(tick.toFloat())
            canvas.drawText(unit.formatValue(tick), plotL - 4f, ty + 3f, axisText)
        }

        val timePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(100, 116, 139)
            textSize = 7.5f
            textAlign = Paint.Align.CENTER
        }
        for (h in listOf(0, 6, 12, 18, 24)) {
            val x = xForMin(h * 60)
            canvas.drawText(String.format(Locale.US, "%02d:00", h), x, top + height - 4f, timePaint)
        }
    }
}
