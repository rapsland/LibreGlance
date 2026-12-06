package com.libreglance.app.ui.screens

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.libreglance.app.data.AgpBucket
import com.libreglance.app.data.ClinicalSeverity
import com.libreglance.app.data.GlucoseLogAnalytics
import com.libreglance.app.data.GlucoseLogEntry
import com.libreglance.app.data.GlucoseLogManager
import com.libreglance.app.data.MedicalAnalysisEngine
import com.libreglance.app.data.MedicalReportSummary
import com.libreglance.app.model.AlarmThresholds
import com.libreglance.app.model.AppState
import com.libreglance.app.model.CareEvent
import com.libreglance.app.model.CareEventCategory
import com.libreglance.app.model.ChartTimeScale
import com.libreglance.app.model.PersonProfile
import com.libreglance.app.model.TrendArrow
import com.libreglance.app.ui.theme.AccentCyan
import com.libreglance.app.ui.theme.GlucoseAmber
import com.libreglance.app.ui.theme.GlucoseGreen
import com.libreglance.app.ui.theme.GlucoseRed
import com.libreglance.app.ui.theme.SurfaceCard
import com.libreglance.app.ui.theme.SurfaceElevated
import com.libreglance.app.ui.theme.TextMuted
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

private enum class AnalyzeRange(val label: String, val durationMs: Long?) {
    DAY_REWIND("Tag für Tag", null),
    DAYS_7("7 Tage", 7L * 24L * 3_600_000L),
    DAYS_14("14 Tage", 14L * 24L * 3_600_000L),
    DAYS_30("30 Tage", 30L * 24L * 3_600_000L),
    ALL("Alles", null)
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AnalyzeScreen(
    state: AppState,
    logManager: GlucoseLogManager,
    onSaveProfile: (PersonProfile) -> Unit,
    onDeleteCustomProfile: (String) -> Unit,
    onAddCareEvent: (CareEvent) -> Unit,
    onDeleteCareEvent: (String) -> Unit,
    onSyncWearableData: (patientId: String, patientName: String) -> Unit,
    onOpenHuaweiHealth: () -> Unit,
    onExportCsvSave: (entries: List<GlucoseLogEntry>, events: List<CareEvent>, personLabel: String) -> Unit,
    onExportPdfSave: (
        entries: List<GlucoseLogEntry>,
        events: List<CareEvent>,
        profile: PersonProfile,
        personLabel: String,
        rangeLabel: String
    ) -> Unit,
    onShareCsv: (entries: List<GlucoseLogEntry>, events: List<CareEvent>, personLabel: String) -> Unit,
    onSharePdf: (
        entries: List<GlucoseLogEntry>,
        events: List<CareEvent>,
        profile: PersonProfile,
        personLabel: String,
        rangeLabel: String
    ) -> Unit
) {
    val unit = state.config.unit

    val defaultSelectedId = state.config.patientId
        .ifBlank { state.patients.firstOrNull()?.id.orEmpty() }
        .ifBlank { state.profiles.keys.firstOrNull().orEmpty() }

    var selectedPatientId by remember(state.patients.size, state.profiles.size) {
        mutableStateOf(defaultSelectedId)
    }
    var selectedRange by remember { mutableStateOf(AnalyzeRange.DAY_REWIND) }
    var selectedDayIndex by remember { mutableIntStateOf(0) }
    var visibleListLimit by remember { mutableIntStateOf(100) }

    var showAddEventDialog by remember { mutableStateOf(false) }
    var editingProfile by remember { mutableStateOf<PersonProfile?>(null) }
    var creatingNewProfile by remember { mutableStateOf(false) }

    val activeProfile = state.profileForPatient(selectedPatientId)
    val personThresholds = activeProfile.toAnalysisThresholds(state.config.alarms)

    val allPersonEntries = remember(
        state.lastSyncMs,
        state.latestReading?.timestampMs,
        selectedPatientId
    ) {
        logManager.getAllEntries(patientId = selectedPatientId.ifBlank { null })
    }
    val allPersonEvents = remember(
        state.lastSyncMs,
        state.eventRevision,
        selectedPatientId
    ) {
        logManager.getCareEvents(patientId = selectedPatientId.ifBlank { null })
    }

    val availableDaysMs = remember(allPersonEntries, allPersonEvents) {
        GlucoseLogAnalytics.computeAvailableDayStartsMs(allPersonEntries, allPersonEvents)
    }
    val safeDayIdx = selectedDayIndex.coerceIn(0, (availableDaysMs.size - 1).coerceAtLeast(0))
    val activeDayStartMs = availableDaysMs.getOrElse(safeDayIdx) { System.currentTimeMillis() }
    val activeDayEndMs = activeDayStartMs + 24L * 3_600_000L - 1L

    val now = System.currentTimeMillis()
    val (windowStartMs, windowEndMs) = when (selectedRange) {
        AnalyzeRange.DAY_REWIND -> activeDayStartMs to activeDayEndMs
        AnalyzeRange.DAYS_7 -> (now - 7L * 24L * 3_600_000L) to now
        AnalyzeRange.DAYS_14 -> (now - 14L * 24L * 3_600_000L) to now
        AnalyzeRange.DAYS_30 -> (now - 30L * 24L * 3_600_000L) to now
        AnalyzeRange.ALL -> null to null
    }

    val entries = remember(allPersonEntries, windowStartMs, windowEndMs) {
        allPersonEntries.filter { e ->
            (windowStartMs == null || e.timestampMs >= windowStartMs) &&
                (windowEndMs == null || e.timestampMs <= windowEndMs)
        }
    }
    val events = remember(allPersonEvents, windowStartMs, windowEndMs) {
        allPersonEvents.filter { ev ->
            (windowStartMs == null || ev.endTimestampMs >= windowStartMs) &&
                (windowEndMs == null || ev.timestampMs <= windowEndMs)
        }
    }
    val eventsDesc = remember(events) { events.sortedByDescending { it.timestampMs } }

    val totalLogCount = remember(state.lastSyncMs, state.latestReading?.timestampMs) {
        logManager.totalEntryCount()
    }
    val logSizeKb = remember(state.lastSyncMs, state.latestReading?.timestampMs) {
        (logManager.logFileSizeBytes() / 1024L).coerceAtLeast(1L)
    }

    val stats = remember(entries, personThresholds) {
        GlucoseLogAnalytics.computeStats(entries, personThresholds)
    }
    val medicalSummary = remember(entries, events, personThresholds, unit, activeProfile) {
        MedicalAnalysisEngine.analyze(
            entries = entries,
            thresholds = personThresholds,
            unit = unit,
            profile = activeProfile,
            events = events
        )
    }
    val agpBuckets = remember(entries, selectedRange) {
        val st = stats
        if (st != null && (st.lastTimestampMs - st.firstTimestampMs) >= 24L * 3_600_000L) {
            GlucoseLogAnalytics.computeAgpProfile(entries)
        } else {
            emptyList()
        }
    }
    val timeBlocks = remember(entries, personThresholds) {
        GlucoseLogAnalytics.computeTimeOfDayBlocks(entries, personThresholds)
    }
    val entriesDesc = remember(entries) { entries.asReversed() }
    val displayedRows = remember(entriesDesc, visibleListLimit) { entriesDesc.take(visibleListLimit) }

    val personLabel = activeProfile.displayName.ifBlank { "Standard-Profil" }
    val dayHeaderFmt = remember { SimpleDateFormat("EEE, dd.MM.yyyy", Locale.GERMANY) }
    val shortDayFmt = remember { SimpleDateFormat("dd.MM.", Locale.GERMANY) }
    val dtFmt = remember { SimpleDateFormat("dd.MM.yy HH:mm", Locale.GERMANY) }

    val effectiveRangeLabel = if (selectedRange == AnalyzeRange.DAY_REWIND) {
        dayHeaderFmt.format(Date(activeDayStartMs))
    } else {
        selectedRange.label
    }

    if (showAddEventDialog) {
        val refTime = if (selectedRange == AnalyzeRange.DAY_REWIND && safeDayIdx > 0) {
            activeDayStartMs + 12L * 3_600_000L
        } else {
            System.currentTimeMillis()
        }
        QuickAddEventDialog(
            patientId = selectedPatientId.ifBlank { activeProfile.id },
            patientName = personLabel,
            referenceNowMs = refTime,
            onDismiss = { showAddEventDialog = false },
            onSaveEvent = { ev ->
                onAddCareEvent(ev)
                showAddEventDialog = false
            }
        )
    }

    if (creatingNewProfile || editingProfile != null) {
        ProfileEditorDialog(
            initialProfile = if (creatingNewProfile) null else editingProfile,
            unit = unit,
            onDismiss = {
                creatingNewProfile = false
                editingProfile = null
            },
            onSaveProfile = { saved ->
                onSaveProfile(saved)
                selectedPatientId = saved.id
                creatingNewProfile = false
                editingProfile = null
            },
            onDeleteCustomProfile = { delId ->
                onDeleteCustomProfile(delId)
                selectedPatientId = state.config.patientId
                creatingNewProfile = false
                editingProfile = null
            }
        )
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // 1. Person Profiles & Individual Analysis Criteria Card
        item {
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(20.dp),
                colors = CardDefaults.cardColors(containerColor = SurfaceCard)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Personen-Profil & Analyse-Kriterien",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = AccentCyan
                        )
                    }

                    // Person / Profile Switcher + "+ Profil erstellen"
                    val allChoices = buildList {
                        val seen = HashSet<String>()
                        for (p in state.patients) {
                            if (seen.add(p.id)) add(p.id to p.displayName)
                        }
                        for ((id, prof) in state.profiles) {
                            if (seen.add(id)) add(id to prof.displayName)
                        }
                    }
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        allChoices.forEach { (id, name) ->
                            FilterChip(
                                selected = selectedPatientId == id,
                                onClick = {
                                    selectedPatientId = id
                                    selectedDayIndex = 0
                                },
                                label = { Text(name) }
                            )
                        }
                        FilterChip(
                            selected = false,
                            onClick = { creatingNewProfile = true },
                            label = { Text("+ Profil erstellen") }
                        )
                    }

                    // Active Person's Individual Criteria Badge + Edit Button
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(SurfaceElevated)
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                            Text(
                                text = "${activeProfile.displayName} · ${activeProfile.preset.labelDe}",
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = "Ziel: ${unit.formatValue(activeProfile.lowMgDl)}–${unit.formatValue(activeProfile.highMgDl)} ${unit.label} · Ziel-TIR ≥ ${activeProfile.targetTirPercent}%" +
                                    if (activeProfile.therapyNotes.isNotBlank()) " · ${activeProfile.therapyNotes}" else "",
                                style = MaterialTheme.typography.bodySmall,
                                color = TextMuted
                            )
                        }
                        OutlinedButton(
                            onClick = { editingProfile = activeProfile }
                        ) {
                            Text("Kriterien")
                        }
                    }

                    // Mode & Range Selector (Day Rewind vs Multi-Day)
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        AnalyzeRange.entries.forEach { range ->
                            FilterChip(
                                selected = selectedRange == range,
                                onClick = {
                                    selectedRange = range
                                    visibleListLimit = 100
                                },
                                label = { Text(range.label) }
                            )
                        }
                    }

                    // Day-by-Day Rewind Controls when in DAY_REWIND mode
                    if (selectedRange == AnalyzeRange.DAY_REWIND) {
                        DayRewindNavigator(
                            availableDaysMs = availableDaysMs,
                            selectedDayIndex = safeDayIdx,
                            dayHeaderFmt = dayHeaderFmt,
                            shortDayFmt = shortDayFmt,
                            onSelectDayIndex = { selectedDayIndex = it }
                        )
                    }

                    Text(
                        text = "Datenbank (SQLite): $totalLogCount Messwerte (${logSizeKb} KB) · Auswahl: ${entries.size} Werte, ${events.size} Tagebuch-Einträge",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextMuted
                    )
                }
            }
        }

        // 1b. Prominent Medical PDF Report & CSV Export Card
        item {
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(20.dp),
                colors = CardDefaults.cardColors(containerColor = SurfaceElevated)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        text = "Medizinischer PDF-Arztbericht & Export",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = AccentCyan
                    )
                    Text(
                        text = "Erstellt einen detaillierten mehrseitigen Arztbericht für „$effectiveRangeLabel“ mit klinischer Bewertung, 5-Zonen-TIR, GMI, %CV, Hypo-/Hyper-Episoden, Verlaufskurve, AGP-Profil, Tagesübersicht & Tagebuch.",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextMuted
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Button(
                            onClick = {
                                onExportPdfSave(entries, events, activeProfile, personLabel, effectiveRangeLabel)
                            },
                            enabled = entries.isNotEmpty() || events.isNotEmpty(),
                            modifier = Modifier.weight(1f)
                        ) {
                            Text("PDF speichern")
                        }
                        FilledTonalButton(
                            onClick = {
                                onSharePdf(entries, events, activeProfile, personLabel, effectiveRangeLabel)
                            },
                            enabled = entries.isNotEmpty() || events.isNotEmpty(),
                            modifier = Modifier.weight(1f)
                        ) {
                            Text("PDF teilen")
                        }
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedButton(
                            onClick = { onExportCsvSave(entries, events, personLabel) },
                            enabled = entries.isNotEmpty() || events.isNotEmpty(),
                            modifier = Modifier.weight(1f)
                        ) {
                            Text("CSV speichern")
                        }
                        OutlinedButton(
                            onClick = { onShareCsv(entries, events, personLabel) },
                            enabled = entries.isNotEmpty() || events.isNotEmpty(),
                            modifier = Modifier.weight(1f)
                        ) {
                            Text("CSV teilen")
                        }
                    }
                }
            }
        }

        // 1c. Detailed Medical Summary Card (Live In-App Clinical Assessment)
        if (medicalSummary != null) {
            item {
                MedicalSummaryCard(
                    summary = medicalSummary,
                    unit = unit,
                    lowMgDl = personThresholds.lowMgDl,
                    highMgDl = personThresholds.highMgDl
                )
            }
        }

        // 2. Interactive Chart with Meals, Drinks, Activities & Sleep Cycles
        item {
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(20.dp),
                colors = CardDefaults.cardColors(containerColor = SurfaceCard)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = if (selectedRange == AnalyzeRange.DAY_REWIND) {
                            "Tagesverlauf (${dayHeaderFmt.format(Date(activeDayStartMs))})"
                        } else {
                            "Gesamt-Verlauf (${selectedRange.label})"
                        },
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold
                    )
                    if (entries.isEmpty() && events.isEmpty()) {
                        Text(
                            text = "Für diesen Zeitraum liegen noch keine Messwerte oder Einträge vor.",
                            style = MaterialTheme.typography.bodySmall,
                            color = TextMuted
                        )
                    } else {
                        FullHistoryChart(
                            entries = entries,
                            events = events,
                            thresholds = personThresholds,
                            unit = unit,
                            fixedStartMs = if (selectedRange == AnalyzeRange.DAY_REWIND) activeDayStartMs else null,
                            fixedEndMs = if (selectedRange == AnalyzeRange.DAY_REWIND) activeDayEndMs else null
                        )
                    }
                }
            }
        }

        // 2b. Compact AGP (00–24h) Profile when multi-day data is available
        if (agpBuckets.size >= 8) {
            item {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(20.dp),
                    colors = CardDefaults.cardColors(containerColor = SurfaceCard)
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = "AGP-Tagesprofil (00–24 Uhr)",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = AccentCyan
                        )
                        Text(
                            text = "Median (Linie), 25–75% Bereich (dunkel) und 5–95% Streuung (hell) über den Tagesverlauf.",
                            style = MaterialTheme.typography.bodySmall,
                            color = TextMuted
                        )
                        AgpProfileChart(
                            buckets = agpBuckets,
                            thresholds = personThresholds,
                            unit = unit
                        )
                    }
                }
            }
        }

        // 3. Quick Diary & Huawei Smartwatch (Health Connect) Sync Card
        item {
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(20.dp),
                colors = CardDefaults.cardColors(containerColor = SurfaceCard)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        text = "Mahlzeiten, Getränke, Bewegung & Schlaf",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = AccentCyan
                    )
                    Text(
                        text = "Vorlagen für Frühstück, Mittagessen, Abendessen, Snack, Getränke (Wasser/Kaffee/Tee) & Aktivitäten – plus automatischer Import von Bewegungsprofil & Schlafzyklen (Tief/Leicht/REM) deiner Huawei Smartwatch über Android Health Connect.",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextMuted
                    )
                    Button(
                        onClick = { showAddEventDialog = true },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("+ Mahlzeit / Getränk / Aktivität eintragen")
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        FilledTonalButton(
                            onClick = {
                                onSyncWearableData(
                                    selectedPatientId.ifBlank { activeProfile.id },
                                    personLabel
                                )
                            },
                            modifier = Modifier.weight(1.25f)
                        ) {
                            Text("Watch-Bewegung & Schlaf")
                        }
                        OutlinedButton(
                            onClick = onOpenHuaweiHealth,
                            modifier = Modifier.weight(0.95f)
                        ) {
                            Text("Huawei Health")
                        }
                    }
                    Text(
                        text = "Tipp für Huawei Smartwatch: Einmalig in Huawei Health → Mein → Datenschutzverwaltung → Datenfreigabe → Health Connect einschalten.",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextMuted
                    )
                }
            }
        }

        // 4. Individual Summary Statistics & 24h Time-of-Day Pattern Card
        item {
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(20.dp),
                colors = CardDefaults.cardColors(containerColor = SurfaceCard)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        text = "Auswertung nach Profil (${activeProfile.displayName})",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold
                    )

                    if (stats == null) {
                        Text(
                            text = "Noch keine Blutzucker-Messwerte im gewählten Zeitraum.",
                            style = MaterialTheme.typography.bodySmall,
                            color = TextMuted
                        )
                    } else {
                        val avgStr = unit.formatValue(stats.averageMgDl.roundToInt())
                        val sdStr = if (unit == com.libreglance.app.model.GlucoseUnit.MG_DL) {
                            "±${stats.stdDevMgDl.roundToInt()}"
                        } else {
                            "±${String.format(Locale.US, "%.1f", stats.stdDevMgDl / 18.0182)}"
                        }
                        val tirMet = stats.inRangePct.roundToInt() >= activeProfile.targetTirPercent
                        val cvPct = stats.cvPercent.roundToInt()
                        val cvOk = stats.cvPercent <= 36.0
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            StatBlock(
                                label = "Durchschnitt",
                                value = "$avgStr ${unit.label}",
                                sub = "SD $sdStr · CV ${cvPct}%${if (cvOk) " ✓" else ""}",
                                color = AccentCyan,
                                modifier = Modifier.weight(1f)
                            )
                            StatBlock(
                                label = "GMI (HbA1c)",
                                value = "${String.format(Locale.US, "%.1f", stats.gmiPercent)}%",
                                sub = "Ziel ≤ ${activeProfile.targetGmiPercent}%",
                                color = if (stats.gmiPercent <= activeProfile.targetGmiPercent) GlucoseGreen else GlucoseAmber,
                                modifier = Modifier.weight(1f)
                            )
                            StatBlock(
                                label = "Min / Max",
                                value = "${unit.formatValue(stats.minMgDl)}–${unit.formatValue(stats.maxMgDl)}",
                                sub = "${stats.count} Werte",
                                color = Color.White,
                                modifier = Modifier.weight(1f)
                            )
                        }

                        Text(
                            text = "Zeit im persönlichen Zielbereich (${unit.formatValue(personThresholds.lowMgDl)}–${unit.formatValue(personThresholds.highMgDl)} ${unit.label}): " +
                                "${stats.inRangePct.roundToInt()}% " +
                                if (tirMet) "✓ (Ziel ≥ ${activeProfile.targetTirPercent}%)" else "(Ziel ≥ ${activeProfile.targetTirPercent}%)",
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.Medium,
                            color = if (tirMet) GlucoseGreen else GlucoseAmber
                        )
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(16.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .background(SurfaceElevated)
                        ) {
                            val vLowW = stats.veryLowPct.toFloat().coerceAtLeast(0f)
                            val lowW = stats.lowPct.toFloat().coerceAtLeast(0f)
                            val okW = stats.inRangePct.toFloat().coerceAtLeast(0f)
                            val highW = stats.highPct.toFloat().coerceAtLeast(0f)
                            val vHighW = stats.veryHighPct.toFloat().coerceAtLeast(0f)

                            if (vLowW > 0.5f) Box(Modifier.weight(vLowW).fillMaxSize().background(GlucoseRed))
                            if (lowW > 0.5f) Box(Modifier.weight(lowW).fillMaxSize().background(GlucoseRed.copy(alpha = 0.65f)))
                            if (okW > 0.5f) Box(Modifier.weight(okW).fillMaxSize().background(GlucoseGreen))
                            if (highW > 0.5f) Box(Modifier.weight(highW).fillMaxSize().background(GlucoseAmber))
                            if (vHighW > 0.5f) Box(Modifier.weight(vHighW).fillMaxSize().background(GlucoseRed))
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = "Niedrig: ${(stats.veryLowPct + stats.lowPct).roundToInt()}%",
                                style = MaterialTheme.typography.bodySmall,
                                color = GlucoseRed
                            )
                            Text(
                                text = "Im Ziel: ${stats.inRangePct.roundToInt()}%",
                                style = MaterialTheme.typography.bodySmall,
                                color = GlucoseGreen
                            )
                            Text(
                                text = "Hoch: ${(stats.highPct + stats.veryHighPct).roundToInt()}%",
                                style = MaterialTheme.typography.bodySmall,
                                color = GlucoseAmber
                            )
                        }

                        // 4-Block Time-of-Day Pattern Analysis
                        if (timeBlocks.isNotEmpty()) {
                            Text(
                                text = "Tageszeit-Muster (Ø & Zielquote):",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.padding(top = 4.dp)
                            )
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                timeBlocks.forEach { blk ->
                                    Column(
                                        modifier = Modifier
                                            .weight(1f)
                                            .clip(RoundedCornerShape(10.dp))
                                            .background(SurfaceElevated)
                                            .padding(8.dp)
                                    ) {
                                        Text(text = blk.labelDe, style = MaterialTheme.typography.labelSmall, color = TextMuted)
                                        Text(
                                            text = unit.formatValue(blk.averageMgDl.roundToInt()),
                                            style = MaterialTheme.typography.titleSmall,
                                            fontWeight = FontWeight.Bold,
                                            color = AccentCyan
                                        )
                                        Text(
                                            text = "${blk.inRangePct.roundToInt()}% OK",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = if (blk.inRangePct >= activeProfile.targetTirPercent) GlucoseGreen else GlucoseAmber
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        // 5. Logged Meals, Drinks, Activities & Sleep Cycles with 2h Glucose Impact
        if (eventsDesc.isNotEmpty()) {
            item {
                Text(
                    text = "Tagebuch & Smartwatch-Aktivitäten (${eventsDesc.size})",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(top = 4.dp)
                )
            }
            items(
                items = eventsDesc.take(60),
                key = { "ev_${it.id}" }
            ) { ev ->
                val impact = remember(ev, allPersonEntries) {
                    GlucoseLogAnalytics.computeEventGlucoseImpact(ev, allPersonEntries)
                }
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp),
                    colors = CardDefaults.cardColors(containerColor = SurfaceCard)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                            Text(
                                text = ev.formattedSummaryDe(),
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = "${dtFmt.format(Date(ev.timestampMs))} · ${ev.source}",
                                style = MaterialTheme.typography.bodySmall,
                                color = TextMuted
                            )
                            if (impact != null) {
                                val deltaText = unit.formatDelta(impact.deltaMgDl)
                                val reactionLabel = when (ev.template.category) {
                                    CareEventCategory.MEAL, CareEventCategory.DRINK -> "2h-Spitze"
                                    CareEventCategory.INSULIN -> "3h-Wirkung"
                                    CareEventCategory.ACTIVITY -> "Nach Bewegung"
                                    CareEventCategory.SLEEP -> "Aufwach-Wert"
                                }
                                Text(
                                    text = "$reactionLabel: ${unit.formatValue(impact.startMgDl)} → ${unit.formatValue(impact.peakOrEndMgDl)} ${unit.label} (Δ $deltaText)",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = AccentCyan
                                )
                            }
                        }
                        OutlinedButton(
                            onClick = { onDeleteCareEvent(ev.id) },
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp),
                            modifier = Modifier.height(30.dp)
                        ) {
                            Text("✕", color = GlucoseRed, fontSize = 12.sp)
                        }
                    }
                }
            }
        }

        // 7.Glucose Log Table
        if (entriesDesc.isNotEmpty()) {
            item {
                Text(
                    text = "Protokollierte Messwerte (${entriesDesc.size})",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(top = 4.dp)
                )
            }

            items(
                items = displayedRows,
                key = { it.key() }
            ) { entry ->
                val valColor = when {
                    entry.mgDl <= personThresholds.veryLowMgDl || entry.mgDl >= personThresholds.veryHighMgDl -> GlucoseRed
                    entry.mgDl <= personThresholds.lowMgDl || entry.mgDl >= personThresholds.highMgDl -> GlucoseAmber
                    else -> GlucoseGreen
                }
                val trend = entry.trend()
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp),
                    colors = CardDefaults.cardColors(containerColor = SurfaceCard)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = dtFmt.format(Date(entry.timestampMs)),
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.Medium
                            )
                            val sub = buildList {
                                if (entry.patientName.isNotBlank()) add(entry.patientName)
                                if (trend != TrendArrow.UNKNOWN) add(trend.labelDe)
                                if (entry.deltaMgDl != null) add("Δ ${unit.formatDelta(entry.deltaMgDl)}")
                            }.joinToString(" · ")
                            if (sub.isNotBlank()) {
                                Text(
                                    text = sub,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = TextMuted
                                )
                            }
                        }
                        Text(
                            text = "${unit.formatValue(entry.mgDl)} ${if (trend != TrendArrow.UNKNOWN) trend.symbol else ""}".trim(),
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = valColor
                        )
                    }
                }
            }

            if (entriesDesc.size > visibleListLimit) {
                item {
                    OutlinedButton(
                        onClick = { visibleListLimit += 200 },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("Weitere 200 Einträge laden (${entriesDesc.size - visibleListLimit} verbleibend)")
                    }
                }
            }
        }

        item {
            Spacer(Modifier.height(12.dp))
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DayRewindNavigator(
    availableDaysMs: List<Long>,
    selectedDayIndex: Int,
    dayHeaderFmt: SimpleDateFormat,
    shortDayFmt: SimpleDateFormat,
    onSelectDayIndex: (Int) -> Unit
) {
    val activeDayMs = availableDaysMs.getOrElse(selectedDayIndex) { System.currentTimeMillis() }
    val relativeLabel = when (selectedDayIndex) {
        0 -> "Heute"
        1 -> "Gestern"
        else -> "Vor $selectedDayIndex Tagen"
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(SurfaceElevated)
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            OutlinedButton(
                onClick = { onSelectDayIndex((selectedDayIndex + 1).coerceAtMost(availableDaysMs.lastIndex)) },
                enabled = selectedDayIndex < availableDaysMs.lastIndex,
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp),
                modifier = Modifier.height(32.dp)
            ) {
                Text("◀ Zurück")
            }

            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    text = relativeLabel,
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Bold,
                    color = AccentCyan
                )
                Text(
                    text = dayHeaderFmt.format(Date(activeDayMs)),
                    style = MaterialTheme.typography.bodySmall,
                    color = TextMuted
                )
            }

            OutlinedButton(
                onClick = { onSelectDayIndex((selectedDayIndex - 1).coerceAtLeast(0)) },
                enabled = selectedDayIndex > 0,
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp),
                modifier = Modifier.height(32.dp)
            ) {
                Text("Vor ▶")
            }
        }

        if (availableDaysMs.size > 2) {
            Slider(
                value = (availableDaysMs.lastIndex - selectedDayIndex).toFloat(),
                onValueChange = { v ->
                    val reversedIdx = availableDaysMs.lastIndex - v.roundToInt()
                    onSelectDayIndex(reversedIdx.coerceIn(0, availableDaysMs.lastIndex))
                },
                valueRange = 0f..availableDaysMs.lastIndex.toFloat(),
                steps = (availableDaysMs.size - 2).coerceAtLeast(0)
            )
        }

        if (availableDaysMs.size > 1) {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                availableDaysMs.take(8).forEachIndexed { idx, dayMs ->
                    val pillText = when (idx) {
                        0 -> "Heute"
                        1 -> "Gestern"
                        else -> shortDayFmt.format(Date(dayMs))
                    }
                    FilterChip(
                        selected = selectedDayIndex == idx,
                        onClick = { onSelectDayIndex(idx) },
                        label = { Text(pillText, fontSize = 11.sp) }
                    )
                }
            }
        }
    }
}

@Composable
private fun StatBlock(
    label: String,
    value: String,
    sub: String,
    color: Color,
    modifier: Modifier = Modifier
) {
    Column(modifier = modifier) {
        Text(text = label, style = MaterialTheme.typography.labelSmall, color = TextMuted)
        Text(text = value, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = color)
        Text(text = sub, style = MaterialTheme.typography.bodySmall, color = TextMuted)
    }
}

@Composable
private fun FullHistoryChart(
    entries: List<GlucoseLogEntry>,
    events: List<CareEvent>,
    thresholds: AlarmThresholds,
    unit: com.libreglance.app.model.GlucoseUnit,
    fixedStartMs: Long? = null,
    fixedEndMs: Long? = null
) {
    val density = LocalDensity.current
    val padLeftPx = with(density) { 34.dp.toPx() }
    val padRightPx = with(density) { 8.dp.toPx() }

    var chartWidthPx by remember { mutableStateOf(1f) }
    var selectedEntry by remember(entries.size, entries.lastOrNull()?.timestampMs, fixedStartMs) {
        mutableStateOf<GlucoseLogEntry?>(null)
    }
    var selectedEvent by remember(events.size, fixedStartMs) {
        mutableStateOf<CareEvent?>(null)
    }

    val startMs = fixedStartMs
        ?: minOf(
            entries.firstOrNull()?.timestampMs ?: Long.MAX_VALUE,
            events.firstOrNull()?.timestampMs ?: Long.MAX_VALUE
        ).takeIf { it != Long.MAX_VALUE } ?: System.currentTimeMillis()
    val endMs = (fixedEndMs
        ?: maxOf(
            entries.lastOrNull()?.timestampMs ?: 0L,
            events.lastOrNull()?.endTimestampMs ?: 0L
        )).coerceAtLeast(startMs + 60_000L)
    val spanMs = (endMs - startMs).coerceAtLeast(60_000L)

    fun selectAtOffsetX(xPx: Float) {
        val plotLeft = padLeftPx
        val plotRight = (chartWidthPx - padRightPx).coerceAtLeast(plotLeft + 40f)
        val plotW = (plotRight - plotLeft).coerceAtLeast(1f)
        val ratio = ((xPx - plotLeft) / plotW).coerceIn(0f, 1f)
        val targetTs = startMs + (ratio * spanMs).toLong()
        selectedEntry = entries.minByOrNull { abs(it.timestampMs - targetTs) }
        selectedEvent = events.firstOrNull { ev ->
            targetTs in (ev.timestampMs - 20 * 60_000L)..(ev.endTimestampMs + 20 * 60_000L)
        }
    }

    val dtFmt = remember { SimpleDateFormat("dd.MM. HH:mm", Locale.GERMANY) }

    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        val active = selectedEntry
        val activeEv = selectedEvent
        if (active != null || activeEv != null) {
            val activeColor = if (active != null) {
                when {
                    active.mgDl <= thresholds.veryLowMgDl || active.mgDl >= thresholds.veryHighMgDl -> GlucoseRed
                    active.mgDl <= thresholds.lowMgDl || active.mgDl >= thresholds.highMgDl -> GlucoseAmber
                    else -> GlucoseGreen
                }
            } else AccentCyan
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(SurfaceElevated)
                    .padding(horizontal = 10.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                val leftInfo = buildString {
                    if (active != null) append(dtFmt.format(Date(active.timestampMs)))
                    else if (activeEv != null) append(dtFmt.format(Date(activeEv.timestampMs)))
                    if (activeEv != null) append(" · ${activeEv.template.emoji} ${activeEv.template.labelDe}")
                }
                Text(
                    text = leftInfo,
                    style = MaterialTheme.typography.bodySmall,
                    color = TextMuted,
                    modifier = Modifier.weight(1f)
                )
                if (active != null) {
                    Text(
                        text = "${unit.formatValue(active.mgDl)} ${unit.label}",
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Bold,
                        color = activeColor
                    )
                }
            }
        }

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(205.dp)
                .clip(RoundedCornerShape(14.dp))
                .background(SurfaceElevated)
                .padding(horizontal = 8.dp, vertical = 8.dp)
        ) {
            Canvas(
                modifier = Modifier
                    .fillMaxSize()
                    .pointerInput(entries, events, startMs, spanMs) {
                        detectTapGestures { offset ->
                            chartWidthPx = size.width.toFloat()
                            selectAtOffsetX(offset.x)
                        }
                    }
                    .pointerInput(entries, events, startMs, spanMs) {
                        detectHorizontalDragGestures { change, _ ->
                            chartWidthPx = size.width.toFloat()
                            change.consume()
                            selectAtOffsetX(change.position.x)
                        }
                    }
            ) {
                chartWidthPx = size.width
                val padLeft = padLeftPx
                val padRight = padRightPx
                val padTop = 14.dp.toPx()
                val padBottom = 20.dp.toPx()
                val plotLeft = padLeft
                val plotRight = (size.width - padRight).coerceAtLeast(plotLeft + 40f)
                val plotW = plotRight - plotLeft
                val chartH = (size.height - padTop - padBottom).coerceAtLeast(50f)
                val axisBottomY = padTop + chartH

                val minVal = min(
                    ChartTimeScale.Y_AXIS_MIN_MG_DL,
                    (entries.minOfOrNull { it.mgDl } ?: 60).toFloat() - 5f
                )
                val maxVal = max(
                    ChartTimeScale.Y_AXIS_MAX_MG_DL,
                    (entries.maxOfOrNull { it.mgDl } ?: 200).toFloat() + 5f
                )

                fun yFor(v: Float): Float {
                    val r = ((v - minVal) / (maxVal - minVal)).coerceIn(0f, 1f)
                    return padTop + chartH * (1f - r)
                }

                fun xFor(ts: Long): Float {
                    val r = ((ts - startMs).toFloat() / spanMs.toFloat()).coerceIn(0f, 1f)
                    return plotLeft + plotW * r
                }

                // Draw Sleep cycle bands (purple/indigo) & Activity bands (teal)
                val emojiPaint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
                    textSize = 11.sp.toPx()
                    textAlign = android.graphics.Paint.Align.CENTER
                }
                for (ev in events) {
                    val x1 = xFor(ev.timestampMs)
                    val x2 = xFor(ev.endTimestampMs)
                    when (ev.template.category) {
                        CareEventCategory.SLEEP -> {
                            val w = (x2 - x1).coerceAtLeast(4.dp.toPx())
                            drawRect(
                                color = Color(0xFF818CF8).copy(alpha = 0.20f),
                                topLeft = Offset(x1, padTop),
                                size = Size(w, chartH)
                            )
                            drawContext.canvas.nativeCanvas.drawText(
                                ev.template.emoji,
                                (x1 + x2) / 2f,
                                padTop + 11.dp.toPx(),
                                emojiPaint
                            )
                        }
                        CareEventCategory.ACTIVITY -> {
                            if (ev.template != com.libreglance.app.model.CareEventTemplate.DAILY_STEPS) {
                                val w = (x2 - x1).coerceAtLeast(3.dp.toPx())
                                drawRect(
                                    color = AccentCyan.copy(alpha = 0.18f),
                                    topLeft = Offset(x1, padTop),
                                    size = Size(w, chartH)
                                )
                                drawContext.canvas.nativeCanvas.drawText(
                                    ev.template.emoji,
                                    x1.coerceIn(plotLeft + 8f, plotRight - 8f),
                                    axisBottomY - 4.dp.toPx(),
                                    emojiPaint
                                )
                            }
                        }
                        CareEventCategory.MEAL, CareEventCategory.DRINK, CareEventCategory.INSULIN -> {
                            val markerColor = if (ev.template.category == CareEventCategory.INSULIN) {
                                Color(0xFFA855F7).copy(alpha = 0.7f)
                            } else {
                                GlucoseAmber.copy(alpha = 0.55f)
                            }
                            drawLine(
                                color = markerColor,
                                start = Offset(x1, padTop + 12.dp.toPx()),
                                end = Offset(x1, axisBottomY),
                                strokeWidth = 1.5f,
                                pathEffect = PathEffect.dashPathEffect(floatArrayOf(6f, 6f), 0f)
                            )
                            drawContext.canvas.nativeCanvas.drawText(
                                ev.template.emoji,
                                x1.coerceIn(plotLeft + 8f, plotRight - 8f),
                                padTop + 10.dp.toPx(),
                                emojiPaint
                            )
                        }
                    }
                }

                val yHigh = yFor(thresholds.highMgDl.toFloat())
                val yLow = yFor(thresholds.lowMgDl.toFloat())

                drawRect(
                    color = GlucoseGreen.copy(alpha = 0.14f),
                    topLeft = Offset(plotLeft, yHigh),
                    size = Size(plotW, (yLow - yHigh).coerceAtLeast(1f))
                )

                val yLabelPaint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
                    color = 0xFF94A3B8.toInt()
                    textSize = 10.sp.toPx()
                    textAlign = android.graphics.Paint.Align.RIGHT
                }
                val yFontOffset = (yLabelPaint.descent() - yLabelPaint.ascent()) / 2f - yLabelPaint.descent()
                for (tickMgDl in ChartTimeScale.Y_AXIS_TICKS_MG_DL) {
                    val ty = yFor(tickMgDl.toFloat())
                    drawLine(
                        color = TextMuted.copy(alpha = 0.22f),
                        start = Offset(plotLeft - 3.dp.toPx(), ty),
                        end = Offset(plotRight, ty),
                        strokeWidth = 1.5f
                    )
                    drawContext.canvas.nativeCanvas.drawText(
                        unit.formatValue(tickMgDl),
                        plotLeft - 5.dp.toPx(),
                        ty + yFontOffset,
                        yLabelPaint
                    )
                }

                drawLine(
                    color = TextMuted.copy(alpha = 0.3f),
                    start = Offset(plotLeft, axisBottomY),
                    end = Offset(plotRight, axisBottomY),
                    strokeWidth = 1.5f
                )

                if (fixedStartMs != null && fixedEndMs != null) {
                    val ticks = ChartTimeScale.computeThreeHourTicks(startMs, endMs)
                    val xPaint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
                        color = 0xFF94A3B8.toInt()
                        textSize = 9.5.sp.toPx()
                        textAlign = android.graphics.Paint.Align.CENTER
                    }
                    var lastX = Float.NEGATIVE_INFINITY
                    for (tMs in ticks) {
                        val tx = xFor(tMs)
                        val lx = tx.coerceIn(plotLeft + 14.dp.toPx(), plotRight - 14.dp.toPx())
                        if (lx - lastX >= 34.dp.toPx()) {
                            drawContext.canvas.nativeCanvas.drawText(
                                ChartTimeScale.formatTickHour(tMs),
                                lx,
                                size.height - 2.dp.toPx(),
                                xPaint
                            )
                            lastX = lx
                        }
                    }
                } else {
                    val xFmt = SimpleDateFormat(
                        if (spanMs > 36L * 3_600_000L) "dd.MM" else "HH:mm",
                        Locale.GERMANY
                    )
                    val xLabelPaint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
                        color = 0xFF94A3B8.toInt()
                        textSize = 10.sp.toPx()
                    }
                    xLabelPaint.textAlign = android.graphics.Paint.Align.LEFT
                    drawContext.canvas.nativeCanvas.drawText(
                        xFmt.format(Date(startMs)),
                        plotLeft,
                        size.height - 2.dp.toPx(),
                        xLabelPaint
                    )
                    xLabelPaint.textAlign = android.graphics.Paint.Align.CENTER
                    drawContext.canvas.nativeCanvas.drawText(
                        xFmt.format(Date(startMs + spanMs / 2L)),
                        plotLeft + plotW / 2f,
                        size.height - 2.dp.toPx(),
                        xLabelPaint
                    )
                    xLabelPaint.textAlign = android.graphics.Paint.Align.RIGHT
                    drawContext.canvas.nativeCanvas.drawText(
                        xFmt.format(Date(endMs)),
                        plotRight,
                        size.height - 2.dp.toPx(),
                        xLabelPaint
                    )
                }

                if (entries.isNotEmpty()) {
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
                    drawPath(
                        path = path,
                        color = AccentCyan,
                        style = Stroke(width = 3.5f, cap = StrokeCap.Round)
                    )
                }

                if (active != null) {
                    val sx = xFor(active.timestampMs)
                    val sy = yFor(active.mgDl.toFloat())
                    drawLine(
                        color = Color.White.copy(alpha = 0.65f),
                        start = Offset(sx, padTop),
                        end = Offset(sx, axisBottomY),
                        strokeWidth = 2f,
                        pathEffect = PathEffect.dashPathEffect(floatArrayOf(8f, 6f), 0f)
                    )
                    drawCircle(
                        color = Color.White,
                        radius = 8.dp.toPx(),
                        center = Offset(sx, sy)
                    )
                    drawCircle(
                        color = AccentCyan,
                        radius = 5.dp.toPx(),
                        center = Offset(sx, sy)
                    )
                }
            }
        }
    }
}

@Composable
private fun AgpProfileChart(
    buckets: List<AgpBucket>,
    thresholds: AlarmThresholds,
    unit: com.libreglance.app.model.GlucoseUnit
) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(175.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(SurfaceElevated)
            .padding(horizontal = 8.dp, vertical = 8.dp)
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val padLeft = 34.dp.toPx()
            val padRight = 10.dp.toPx()
            val padTop = 10.dp.toPx()
            val padBottom = 18.dp.toPx()
            val plotLeft = padLeft
            val plotRight = (size.width - padRight).coerceAtLeast(plotLeft + 40f)
            val plotW = plotRight - plotLeft
            val chartH = (size.height - padTop - padBottom).coerceAtLeast(40f)
            val axisBottomY = padTop + chartH

            val rawMin = buckets.minOfOrNull { it.p5 } ?: 60f
            val rawMax = buckets.maxOfOrNull { it.p95 } ?: 200f
            val minVal = min(50f, rawMin - 10f).coerceAtLeast(35f)
            val maxVal = max(250f, rawMax + 10f).coerceAtMost(400f)

            fun yFor(v: Float): Float {
                val r = ((v - minVal) / (maxVal - minVal)).coerceIn(0f, 1f)
                return padTop + chartH * (1f - r)
            }

            fun xForMin(minOfDay: Int): Float {
                val r = (minOfDay / 1440f).coerceIn(0f, 1f)
                return plotLeft + plotW * r
            }

            val yHigh = yFor(thresholds.highMgDl.toFloat())
            val yLow = yFor(thresholds.lowMgDl.toFloat())
            drawRect(
                color = GlucoseGreen.copy(alpha = 0.12f),
                topLeft = Offset(plotLeft, yHigh),
                size = Size(plotW, (yLow - yHigh).coerceAtLeast(1f))
            )

            // 5-95% band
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
            drawPath(outerPath, color = AccentCyan.copy(alpha = 0.16f))

            // 25-75% band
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
            drawPath(innerPath, color = AccentCyan.copy(alpha = 0.34f))

            // 50% median line
            val medianPath = Path()
            buckets.forEachIndexed { idx, b ->
                val x = xForMin(b.minuteOfDay)
                val y = yFor(b.p50)
                if (idx == 0) medianPath.moveTo(x, y) else medianPath.lineTo(x, y)
            }
            drawPath(
                path = medianPath,
                color = AccentCyan,
                style = Stroke(width = 4f, cap = StrokeCap.Round)
            )

            val yLabelPaint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
                color = 0xFF94A3B8.toInt()
                textSize = 9.5.sp.toPx()
                textAlign = android.graphics.Paint.Align.RIGHT
            }
            val yFontOffset = (yLabelPaint.descent() - yLabelPaint.ascent()) / 2f - yLabelPaint.descent()
            for (tickMgDl in ChartTimeScale.Y_AXIS_TICKS_MG_DL) {
                val ty = yFor(tickMgDl.toFloat())
                drawLine(
                    color = TextMuted.copy(alpha = 0.22f),
                    start = Offset(plotLeft - 3.dp.toPx(), ty),
                    end = Offset(plotRight, ty),
                    strokeWidth = 1.2f
                )
                drawContext.canvas.nativeCanvas.drawText(
                    unit.formatValue(tickMgDl),
                    plotLeft - 5.dp.toPx(),
                    ty + yFontOffset,
                    yLabelPaint
                )
            }

            drawLine(
                color = TextMuted.copy(alpha = 0.3f),
                start = Offset(plotLeft, axisBottomY),
                end = Offset(plotRight, axisBottomY),
                strokeWidth = 1.5f
            )

            val xLabelPaint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
                color = 0xFF94A3B8.toInt()
                textSize = 9.5.sp.toPx()
                textAlign = android.graphics.Paint.Align.CENTER
            }
            for (h in listOf(0, 6, 12, 18, 24)) {
                val tx = xForMin(h * 60).coerceIn(plotLeft + 12.dp.toPx(), plotRight - 12.dp.toPx())
                drawContext.canvas.nativeCanvas.drawText(
                    String.format(Locale.US, "%02d:00", h),
                    tx,
                    size.height - 2.dp.toPx(),
                    xLabelPaint
                )
            }
        }
    }
}

@Composable
private fun MedicalSummaryCard(
    summary: MedicalReportSummary,
    unit: com.libreglance.app.model.GlucoseUnit,
    lowMgDl: Int,
    highMgDl: Int
) {
    val gradeColor = when {
        summary.stats.veryLowPct >= 1.0 || summary.tbrTotalPct >= 4.0 -> GlucoseRed
        summary.stats.inRangePct >= summary.targetTirPercent && summary.stats.cvPercent <= 36.0 -> GlucoseGreen
        else -> GlucoseAmber
    }

    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = SurfaceCard)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(
                text = "Medizinische Zusammenfassung",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = AccentCyan
            )

            // Clinical Overall Grade Banner
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(gradeColor.copy(alpha = 0.14f))
                    .padding(horizontal = 12.dp, vertical = 9.dp)
            ) {
                Text(
                    text = summary.overallGradeDe,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = gradeColor
                )
            }

            // Key Clinical Metrics Row
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(10.dp))
                        .background(SurfaceElevated)
                        .padding(10.dp)
                ) {
                    Text("Median / IQR", style = MaterialTheme.typography.labelSmall, color = TextMuted)
                    Text(
                        text = "${unit.formatValue(summary.medianMgDl)} ${unit.label}",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = AccentCyan
                    )
                    Text(
                        text = "${unit.formatValue(summary.p25MgDl)}–${unit.formatValue(summary.p75MgDl)}",
                        style = MaterialTheme.typography.labelSmall,
                        color = TextMuted
                    )
                }
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(10.dp))
                        .background(SurfaceElevated)
                        .padding(10.dp)
                ) {
                    Text("Hypo-Episoden", style = MaterialTheme.typography.labelSmall, color = TextMuted)
                    Text(
                        text = "${summary.hypoEpisodes.size}x",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = if (summary.hypoEpisodes.isEmpty()) GlucoseGreen else GlucoseRed
                    )
                    Text(
                        text = "Nachts: ${summary.nocturnalHypoCount} · Stark: ${summary.severeHypoCount}",
                        style = MaterialTheme.typography.labelSmall,
                        color = TextMuted
                    )
                }
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(10.dp))
                        .background(SurfaceElevated)
                        .padding(10.dp)
                ) {
                    Text("Hyper-Episoden", style = MaterialTheme.typography.labelSmall, color = TextMuted)
                    Text(
                        text = "${summary.hyperEpisodes.size}x",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = if (summary.hyperEpisodes.isEmpty()) GlucoseGreen else GlucoseAmber
                    )
                    Text(
                        text = "Stark: ${summary.severeHyperCount} · ${summary.activeDays}d (~${summary.sensorCoveragePct.roundToInt()}%)",
                        style = MaterialTheme.typography.labelSmall,
                        color = TextMuted
                    )
                }
            }

            // 5-Zone Distribution Legend
            Text(
                text = "5-Zonen (${unit.formatValue(lowMgDl)}–${unit.formatValue(highMgDl)} ${unit.label}): " +
                    "Stark tief ${String.format(Locale.GERMANY, "%.1f", summary.stats.veryLowPct)}% · " +
                    "Tief ${String.format(Locale.GERMANY, "%.1f", summary.stats.lowPct)}% · " +
                    "Ziel ${summary.stats.inRangePct.roundToInt()}% · " +
                    "Hoch ${String.format(Locale.GERMANY, "%.1f", summary.stats.highPct)}% · " +
                    "Stark hoch ${String.format(Locale.GERMANY, "%.1f", summary.stats.veryHighPct)}%",
                style = MaterialTheme.typography.labelSmall,
                color = TextMuted
            )

            // Clinical Findings List
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                summary.findings.forEach { finding ->
                    val badgeColor = when (finding.severity) {
                        ClinicalSeverity.OK -> GlucoseGreen
                        ClinicalSeverity.NOTICE -> GlucoseAmber
                        ClinicalSeverity.WARNING -> GlucoseRed
                    }
                    val badgeLabel = when (finding.severity) {
                        ClinicalSeverity.OK -> "OK"
                        ClinicalSeverity.NOTICE -> "HINWEIS"
                        ClinicalSeverity.WARNING -> "ACHTUNG"
                    }
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(SurfaceElevated)
                            .padding(horizontal = 12.dp, vertical = 9.dp),
                        verticalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        Text(
                            text = "[$badgeLabel] ${finding.title}",
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = FontWeight.SemiBold,
                            color = badgeColor
                        )
                        Text(
                            text = finding.detail,
                            style = MaterialTheme.typography.bodySmall,
                            color = TextMuted
                        )
                    }
                }
            }

            Text(
                text = "Hinweis: Automatische CGM-Auswertung zur ärztlichen Besprechung – ersetzt keine ärztliche Diagnose.",
                style = MaterialTheme.typography.labelSmall,
                color = TextMuted
            )
        }
    }
}
