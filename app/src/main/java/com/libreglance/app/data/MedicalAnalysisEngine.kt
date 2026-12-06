package com.libreglance.app.data

import com.libreglance.app.model.AlarmThresholds
import com.libreglance.app.model.CareEvent
import com.libreglance.app.model.CareEventCategory
import com.libreglance.app.model.GlucoseUnit
import com.libreglance.app.model.PersonProfile
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import kotlin.math.abs
import kotlin.math.roundToInt

enum class ClinicalSeverity {
    OK,
    NOTICE,
    WARNING
}

data class ClinicalFinding(
    val severity: ClinicalSeverity,
    val title: String,
    val detail: String
)

data class GlycemicEpisode(
    val isHypo: Boolean,
    val isSevere: Boolean,
    val startMs: Long,
    val endMs: Long,
    val durationMinutes: Int,
    val extremeMgDl: Int,
    val readingCount: Int,
    val isNocturnal: Boolean
)

data class DailyGlucoseSummary(
    val dayStartMs: Long,
    val dateLabel: String,
    val count: Int,
    val averageMgDl: Double,
    val inRangePct: Double,
    val lowPct: Double,
    val highPct: Double,
    val minMgDl: Int,
    val maxMgDl: Int,
    val cvPercent: Double
)

data class PhaseDetailStats(
    val labelDe: String,
    val count: Int,
    val averageMgDl: Double,
    val inRangePct: Double,
    val belowRangePct: Double,
    val aboveRangePct: Double,
    val minMgDl: Int,
    val maxMgDl: Int
)

data class EventCategorySummary(
    val labelDe: String,
    val count: Int,
    val totalAmount: Int,
    val avgDeltaMgDl: Int?
)

data class MedicalReportSummary(
    val stats: GlucoseAnalysisStats,
    val medianMgDl: Int,
    val p25MgDl: Int,
    val p75MgDl: Int,
    val minTimestampMs: Long,
    val maxTimestampMs: Long,
    val activeDays: Int,
    val sensorCoveragePct: Double,
    val targetTirPercent: Int,
    val tbrTotalPct: Double,
    val tarTotalPct: Double,
    val hypoEpisodes: List<GlycemicEpisode>,
    val hyperEpisodes: List<GlycemicEpisode>,
    val nocturnalHypoCount: Int,
    val severeHypoCount: Int,
    val severeHyperCount: Int,
    val phases: List<PhaseDetailStats>,
    val dailySummaries: List<DailyGlucoseSummary>,
    val eventSummaries: List<EventCategorySummary>,
    val findings: List<ClinicalFinding>,
    val overallGradeDe: String
)

object MedicalAnalysisEngine {

    private const val EPISODE_GAP_MS = 35L * 60_000L

    fun analyze(
        entries: List<GlucoseLogEntry>,
        thresholds: AlarmThresholds,
        unit: GlucoseUnit = GlucoseUnit.MG_DL,
        profile: PersonProfile? = null,
        events: List<CareEvent> = emptyList(),
        timeZone: TimeZone = TimeZone.getDefault()
    ): MedicalReportSummary? {
        if (entries.isEmpty()) return null
        val sorted = entries.sortedBy { it.timestampMs }
        val stats = GlucoseLogAnalytics.computeStats(sorted, thresholds) ?: return null
        val targetTir = profile?.targetTirPercent ?: 70

        val mgValues = sorted.map { it.mgDl }.sorted()
        val p25 = percentile(mgValues, 0.25)
        val p50 = percentile(mgValues, 0.50)
        val p75 = percentile(mgValues, 0.75)

        val minEntry = sorted.minBy { it.mgDl }
        val maxEntry = sorted.maxBy { it.mgDl }

        val cal = Calendar.getInstance(timeZone)
        val dayFmt = SimpleDateFormat("dd.MM.yyyy", Locale.GERMANY).apply { this.timeZone = timeZone }
        val dayBuckets = LinkedHashMap<Long, ArrayList<GlucoseLogEntry>>()
        for (e in sorted) {
            val dayStart = dayStartOf(e.timestampMs, cal)
            dayBuckets.getOrPut(dayStart) { ArrayList() }.add(e)
        }
        val activeDays = dayBuckets.size.coerceAtLeast(1)

        // Estimate CGM sensor coverage: typical LibreLinkUp sync is 1-5 min; use median observed interval
        // clamped to [1, 15] min, or 5 min fallback, compared against total span.
        val spanMs = (stats.lastTimestampMs - stats.firstTimestampMs).coerceAtLeast(5L * 60_000L)
        val intervals = ArrayList<Long>()
        for (i in 1 until sorted.size) {
            val diff = sorted[i].timestampMs - sorted[i - 1].timestampMs
            if (diff in 30_000L..30L * 60_000L) intervals.add(diff)
        }
        val expectedStepMs = if (intervals.isNotEmpty()) {
            intervals.sort()
            intervals[intervals.size / 2].coerceIn(60_000L, 15L * 60_000L)
        } else {
            5L * 60_000L
        }
        val expectedReadings = (spanMs.toDouble() / expectedStepMs.toDouble()).coerceAtLeast(1.0) + 1.0
        val coveragePct = ((sorted.size.toDouble() / expectedReadings) * 100.0).coerceIn(0.0, 100.0)

        val hypoEpisodes = detectEpisodes(sorted, thresholds, isHypo = true, timeZone = timeZone)
        val hyperEpisodes = detectEpisodes(sorted, thresholds, isHypo = false, timeZone = timeZone)
        val nocturnalHypos = hypoEpisodes.count { it.isNocturnal }
        val severeHypos = hypoEpisodes.count { it.isSevere }
        val severeHypers = hyperEpisodes.count { it.isSevere }

        val phases = computePhaseDetails(sorted, thresholds, timeZone)
        val dailySummaries = dayBuckets.entries
            .sortedByDescending { it.key }
            .mapNotNull { (dayStart, dayList) ->
                val ds = GlucoseLogAnalytics.computeStats(dayList, thresholds) ?: return@mapNotNull null
                DailyGlucoseSummary(
                    dayStartMs = dayStart,
                    dateLabel = dayFmt.format(Date(dayStart)),
                    count = ds.count,
                    averageMgDl = ds.averageMgDl,
                    inRangePct = ds.inRangePct,
                    lowPct = ds.lowPct + ds.veryLowPct,
                    highPct = ds.highPct + ds.veryHighPct,
                    minMgDl = ds.minMgDl,
                    maxMgDl = ds.maxMgDl,
                    cvPercent = ds.cvPercent
                )
            }

        val eventSummaries = computeEventSummaries(events, sorted)

        val tbrTotal = stats.veryLowPct + stats.lowPct
        val tarTotal = stats.highPct + stats.veryHighPct

        val findings = buildClinicalFindings(
            stats = stats,
            thresholds = thresholds,
            unit = unit,
            targetTir = targetTir,
            tbrTotal = tbrTotal,
            tarTotal = tarTotal,
            activeDays = activeDays,
            coveragePct = coveragePct,
            hypoEpisodes = hypoEpisodes,
            hyperEpisodes = hyperEpisodes,
            nocturnalHypos = nocturnalHypos,
            severeHypos = severeHypos,
            severeHypers = severeHypers,
            phases = phases,
            eventSummaries = eventSummaries
        )

        val overallGrade = when {
            stats.veryLowPct >= 1.0 || tbrTotal >= 4.0 -> "Erhöhtes Hypoglykämie-Risiko"
            stats.inRangePct >= targetTir && stats.cvPercent <= 36.0 && stats.veryHighPct < 5.0 ->
                "Sehr gute, stabile Glukoseeinstellung"
            stats.inRangePct >= targetTir -> "Zielbereich erreicht (Variabilität beachten)"
            stats.inRangePct >= (targetTir - 15).coerceAtLeast(45) -> "Teilweise im Zielbereich – Optimierungspotenzial"
            else -> "Deutliche Abweichung vom Zielbereich – ärztliche Rücksprache empfohlen"
        }

        return MedicalReportSummary(
            stats = stats,
            medianMgDl = p50,
            p25MgDl = p25,
            p75MgDl = p75,
            minTimestampMs = minEntry.timestampMs,
            maxTimestampMs = maxEntry.timestampMs,
            activeDays = activeDays,
            sensorCoveragePct = coveragePct,
            targetTirPercent = targetTir,
            tbrTotalPct = tbrTotal,
            tarTotalPct = tarTotal,
            hypoEpisodes = hypoEpisodes,
            hyperEpisodes = hyperEpisodes,
            nocturnalHypoCount = nocturnalHypos,
            severeHypoCount = severeHypos,
            severeHyperCount = severeHypers,
            phases = phases,
            dailySummaries = dailySummaries,
            eventSummaries = eventSummaries,
            findings = findings,
            overallGradeDe = overallGrade
        )
    }

    private fun detectEpisodes(
        sorted: List<GlucoseLogEntry>,
        thresholds: AlarmThresholds,
        isHypo: Boolean,
        timeZone: TimeZone
    ): List<GlycemicEpisode> {
        val episodes = ArrayList<GlycemicEpisode>()
        val cal = Calendar.getInstance(timeZone)
        var current = ArrayList<GlucoseLogEntry>()

        fun flush() {
            if (current.isEmpty()) return
            val first = current.first()
            val last = current.last()
            val durationMin = (((last.timestampMs - first.timestampMs) / 60_000L).toInt()).coerceAtLeast(1)
            // Count as clinical episode if >= 2 readings or duration >= 10 min or severe single reading
            val extreme = if (isHypo) current.minOf { it.mgDl } else current.maxOf { it.mgDl }
            val severe = if (isHypo) extreme <= thresholds.veryLowMgDl else extreme >= thresholds.veryHighMgDl
            if (current.size >= 2 || durationMin >= 10 || severe) {
                cal.timeInMillis = first.timestampMs
                val startHour = cal.get(Calendar.HOUR_OF_DAY)
                val isNight = startHour in 0..5
                episodes.add(
                    GlycemicEpisode(
                        isHypo = isHypo,
                        isSevere = severe,
                        startMs = first.timestampMs,
                        endMs = last.timestampMs,
                        durationMinutes = durationMin,
                        extremeMgDl = extreme,
                        readingCount = current.size,
                        isNocturnal = isNight
                    )
                )
            }
            current = ArrayList()
        }

        for (e in sorted) {
            val matches = if (isHypo) e.mgDl <= thresholds.lowMgDl else e.mgDl >= thresholds.highMgDl
            if (matches) {
                if (current.isNotEmpty() && (e.timestampMs - current.last().timestampMs) > EPISODE_GAP_MS) {
                    flush()
                }
                current.add(e)
            } else {
                flush()
            }
        }
        flush()
        return episodes
    }

    private fun computePhaseDetails(
        sorted: List<GlucoseLogEntry>,
        thresholds: AlarmThresholds,
        timeZone: TimeZone
    ): List<PhaseDetailStats> {
        val cal = Calendar.getInstance(timeZone)
        val buckets = Array(4) { ArrayList<Int>() }
        for (e in sorted) {
            cal.timeInMillis = e.timestampMs
            val idx = (cal.get(Calendar.HOUR_OF_DAY) / 6).coerceIn(0, 3)
            buckets[idx].add(e.mgDl)
        }
        val labels = listOf("Nacht (00–06)", "Morgen (06–12)", "Nachmittag (12–18)", "Abend (18–24)")
        return labels.mapIndexedNotNull { idx, label ->
            val vals = buckets[idx]
            if (vals.isEmpty()) null
            else {
                val n = vals.size.toDouble()
                val below = vals.count { it <= thresholds.lowMgDl }
                val above = vals.count { it >= thresholds.highMgDl }
                val inRange = vals.size - below - above
                PhaseDetailStats(
                    labelDe = label,
                    count = vals.size,
                    averageMgDl = vals.average(),
                    inRangePct = inRange * 100.0 / n,
                    belowRangePct = below * 100.0 / n,
                    aboveRangePct = above * 100.0 / n,
                    minMgDl = vals.min(),
                    maxMgDl = vals.max()
                )
            }
        }
    }

    private fun computeEventSummaries(
        events: List<CareEvent>,
        sortedEntries: List<GlucoseLogEntry>
    ): List<EventCategorySummary> {
        if (events.isEmpty()) return emptyList()
        val categories = listOf(
            CareEventCategory.MEAL to "Mahlzeiten",
            CareEventCategory.DRINK to "Getränke",
            CareEventCategory.INSULIN to "Insulin",
            CareEventCategory.ACTIVITY to "Bewegung",
            CareEventCategory.SLEEP to "Schlaf"
        )
        return categories.mapNotNull { (cat, label) ->
            val matching = events.filter { it.template.category == cat }
            if (matching.isEmpty()) null
            else {
                val deltas = matching.mapNotNull {
                    GlucoseLogAnalytics.computeEventGlucoseImpact(it, sortedEntries)?.deltaMgDl
                }
                EventCategorySummary(
                    labelDe = label,
                    count = matching.size,
                    totalAmount = matching.sumOf { it.amountValue.coerceAtLeast(0) },
                    avgDeltaMgDl = if (deltas.isNotEmpty()) deltas.average().roundToInt() else null
                )
            }
        }
    }

    private fun buildClinicalFindings(
        stats: GlucoseAnalysisStats,
        thresholds: AlarmThresholds,
        unit: GlucoseUnit,
        targetTir: Int,
        tbrTotal: Double,
        tarTotal: Double,
        activeDays: Int,
        coveragePct: Double,
        hypoEpisodes: List<GlycemicEpisode>,
        hyperEpisodes: List<GlycemicEpisode>,
        nocturnalHypos: Int,
        severeHypos: Int,
        severeHypers: Int,
        phases: List<PhaseDetailStats>,
        eventSummaries: List<EventCategorySummary>
    ): List<ClinicalFinding> {
        val list = ArrayList<ClinicalFinding>()

        // 1. Time in Range (TIR)
        val tirInt = stats.inRangePct.roundToInt()
        val tirSeverity = when {
            stats.inRangePct >= targetTir -> ClinicalSeverity.OK
            stats.inRangePct >= (targetTir - 15).coerceAtLeast(45) -> ClinicalSeverity.NOTICE
            else -> ClinicalSeverity.WARNING
        }
        list.add(
            ClinicalFinding(
                severity = tirSeverity,
                title = "Zeit im Zielbereich (TIR): $tirInt% (Ziel ≥ $targetTir%)",
                detail = if (stats.inRangePct >= targetTir) {
                    "Der klinische Zielwert im Bereich ${unit.formatValue(thresholds.lowMgDl)}–${unit.formatValue(thresholds.highMgDl)} ${unit.label} wird erreicht."
                } else {
                    "Der Anteil im Zielbereich liegt ${targetTir - tirInt} Prozentpunkte unter dem persönlichen Zielwert."
                }
            )
        )

        // 2. Hypoglycemia Safety (TBR < 4%, Very Low < 1%)
        val tbrStr = String.format(Locale.GERMANY, "%.1f", tbrTotal)
        val veryLowStr = String.format(Locale.GERMANY, "%.1f", stats.veryLowPct)
        val hypoSeverity = when {
            stats.veryLowPct >= 1.0 || severeHypos > 0 || tbrTotal >= 4.0 -> ClinicalSeverity.WARNING
            tbrTotal > 0.0 || hypoEpisodes.isNotEmpty() -> ClinicalSeverity.NOTICE
            else -> ClinicalSeverity.OK
        }
        val hypoDetail = buildString {
            append("Unterzuckerung gesamt: $tbrStr% (Ziel < 4%), stark niedrig (≤ ${unit.formatValue(thresholds.veryLowMgDl)} ${unit.label}): $veryLowStr% (Ziel < 1%).")
            if (hypoEpisodes.isNotEmpty()) {
                append(" ${hypoEpisodes.size} Hypo-Episode(n)")
                if (nocturnalHypos > 0) append(", davon $nocturnalHypos nachts (00–06 Uhr)")
                append(".")
            }
        }
        list.add(
            ClinicalFinding(
                severity = hypoSeverity,
                title = if (hypoSeverity == ClinicalSeverity.OK) {
                    "Hypoglykämie-Sicherheit: Unauffällig"
                } else {
                    "Hypoglykämie-Risiko prüfen (${hypoEpisodes.size} Episoden)"
                },
                detail = hypoDetail
            )
        )

        // 3. Hyperglycemia Burden (TAR < 25%, Very High < 5%)
        val tarStr = String.format(Locale.GERMANY, "%.1f", tarTotal)
        val veryHighStr = String.format(Locale.GERMANY, "%.1f", stats.veryHighPct)
        val hyperSeverity = when {
            stats.veryHighPct >= 5.0 || tarTotal >= 35.0 -> ClinicalSeverity.WARNING
            tarTotal >= 25.0 || severeHypers > 0 -> ClinicalSeverity.NOTICE
            else -> ClinicalSeverity.OK
        }
        list.add(
            ClinicalFinding(
                severity = hyperSeverity,
                title = "Hyperglykämie-Anteil (TAR): $tarStr% (Ziel < 25%)",
                detail = "Stark erhöht (≥ ${unit.formatValue(thresholds.veryHighMgDl)} ${unit.label}): $veryHighStr% (Ziel < 5%)." +
                    if (hyperEpisodes.isNotEmpty()) " ${hyperEpisodes.size} Hyper-Episode(n) erkannt." else " Keine anhaltenden Hyper-Episoden."
            )
        )

        // 4. Glycemic Variability (%CV <= 36%) & GMI
        val cvStr = String.format(Locale.GERMANY, "%.1f", stats.cvPercent)
        val gmiStr = String.format(Locale.GERMANY, "%.1f", stats.gmiPercent)
        val cvSeverity = when {
            stats.cvPercent <= 36.0 -> ClinicalSeverity.OK
            stats.cvPercent <= 42.0 -> ClinicalSeverity.NOTICE
            else -> ClinicalSeverity.WARNING
        }
        list.add(
            ClinicalFinding(
                severity = cvSeverity,
                title = "Glukose-Stabilität (%CV $cvStr%) & GMI $gmiStr%",
                detail = if (stats.cvPercent <= 36.0) {
                    "Stabile Glukoseschwankungen (klinischer Zielwert ≤ 36%). Geschätzter Labor-HbA1c (GMI): $gmiStr%."
                } else {
                    "Erhöhte Glukoseschwankungen (> 36% gelten klinisch als instabil). Geschätzter HbA1c (GMI): $gmiStr%."
                }
            )
        )

        // 5. Time-of-Day Pattern (best vs worst phase, plus dawn trend)
        if (phases.size >= 2) {
            val worstPhase = phases.minBy { it.inRangePct }
            val bestPhase = phases.maxBy { it.inRangePct }
            val phaseSpread = bestPhase.inRangePct - worstPhase.inRangePct
            if (phaseSpread >= 10.0) {
                list.add(
                    ClinicalFinding(
                        severity = if (worstPhase.inRangePct < 55.0) ClinicalSeverity.WARNING else ClinicalSeverity.NOTICE,
                        title = "Tageszeit-Muster: Auffälligste Phase ${worstPhase.labelDe}",
                        detail = "${worstPhase.labelDe}: Ø ${unit.formatValue(worstPhase.averageMgDl.roundToInt())} ${unit.label} (${worstPhase.inRangePct.roundToInt()}% TIR) vs. stabilste Phase ${bestPhase.labelDe} (${bestPhase.inRangePct.roundToInt()}% TIR)."
                    )
                )
            }
            val night = phases.firstOrNull { it.labelDe.startsWith("Nacht") }
            val morning = phases.firstOrNull { it.labelDe.startsWith("Morgen") }
            if (night != null && morning != null && (morning.averageMgDl - night.averageMgDl) >= 20.0) {
                list.add(
                    ClinicalFinding(
                        severity = ClinicalSeverity.NOTICE,
                        title = "Morgenanstieg (Dawn-Phänomen möglich)",
                        detail = "Durchschnitt steigt von Nacht (${unit.formatValue(night.averageMgDl.roundToInt())}) auf Morgen (${unit.formatValue(morning.averageMgDl.roundToInt())} ${unit.label}) um +${unit.formatValue((morning.averageMgDl - night.averageMgDl).roundToInt())} ${unit.label}."
                    )
                )
            }
        }

        // 6. Meal / Insulin correlation if logged
        val mealSummary = eventSummaries.firstOrNull { it.labelDe == "Mahlzeiten" && it.avgDeltaMgDl != null }
        if (mealSummary != null && abs(mealSummary.avgDeltaMgDl!!) >= 15) {
            list.add(
                ClinicalFinding(
                    severity = if (mealSummary.avgDeltaMgDl >= 50) ClinicalSeverity.NOTICE else ClinicalSeverity.OK,
                    title = "Postprandiale Reaktion (${mealSummary.count} Mahlzeiten)",
                    detail = "Mittlere 2h-Spitze nach Mahlzeiten: Δ ${unit.formatDelta(mealSummary.avgDeltaMgDl)} ${unit.label}."
                )
            )
        }

        // 7. Data sufficiency (14-day AGP standard)
        if (activeDays < 14 || coveragePct < 70.0) {
            list.add(
                ClinicalFinding(
                    severity = ClinicalSeverity.NOTICE,
                    title = "Datenbasis: $activeDays Tag(e) · Sensor-Abdeckung ~${coveragePct.roundToInt()}%",
                    detail = "Für ein klinisches Standard-AGP werden ≥ 14 Tage mit ≥ 70% aktiver Sensorzeit empfohlen."
                )
            )
        }

        return list
    }

    private fun percentile(sorted: List<Int>, q: Double): Int {
        if (sorted.isEmpty()) return 0
        if (sorted.size == 1) return sorted[0]
        val pos = q.coerceIn(0.0, 1.0) * (sorted.size - 1)
        val lo = pos.toInt()
        val hi = (lo + 1).coerceAtMost(sorted.lastIndex)
        val frac = pos - lo
        return (sorted[lo] + (sorted[hi] - sorted[lo]) * frac).roundToInt()
    }

    private fun dayStartOf(ts: Long, cal: Calendar): Long {
        cal.timeInMillis = ts
        cal.set(Calendar.HOUR_OF_DAY, 0)
        cal.set(Calendar.MINUTE, 0)
        cal.set(Calendar.SECOND, 0)
        cal.set(Calendar.MILLISECOND, 0)
        return cal.timeInMillis
    }
}
