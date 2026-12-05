package com.libreglance.app.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.libreglance.app.model.AppState
import com.libreglance.app.model.CareEvent
import com.libreglance.app.model.CareEventCategory
import com.libreglance.app.model.ChartTimeScale
import com.libreglance.app.model.ConnectionState
import com.libreglance.app.model.GlucosePoint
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

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun DashboardScreen(
    state: AppState,
    recentEvents: List<CareEvent>,
    onAddCareEvent: (CareEvent) -> Unit,
    onRefreshNow: () -> Unit,
    onToggleService: (Boolean) -> Unit,
    onToggleSnooze: () -> Unit,
    onPushToWatch: () -> Unit,
    onSelectPatient: (String) -> Unit,
    onSelectChartRangeHours: (Int) -> Unit,
    onSelectWidgetChartRangeHours: (Int) -> Unit,
    onPinCompactWidget: (String?) -> Unit,
    onPinGraphWidget: (String?) -> Unit,
    onPinSeniorWidget: (String?) -> Unit,
    onStartDemo: () -> Unit,
    onOpenSetup: () -> Unit
) {
    val reading = state.latestReading
    val unit = state.config.unit
    val valueColor = Color(state.classifyColorArgb())
    val timeFmt = SimpleDateFormat("HH:mm", Locale.GERMANY)
    var widgetPinPatientId by remember(state.config.patientId) { mutableStateOf(state.config.patientId) }
    var showAddEventDialog by remember { mutableStateOf(false) }

    if (showAddEventDialog) {
        QuickAddEventDialog(
            patientId = state.config.patientId.ifBlank { "default" },
            patientName = state.config.patientName.ifBlank { "Sensor" },
            onDismiss = { showAddEventDialog = false },
            onSaveEvent = { ev ->
                onAddCareEvent(ev)
                showAddEventDialog = false
            }
        )
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // Status pill
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                val dotColor = when (state.connectionState) {
                    ConnectionState.CONNECTED -> GlucoseGreen
                    ConnectionState.DEMO -> AccentCyan
                    ConnectionState.CONNECTING -> GlucoseAmber
                    ConnectionState.ERROR, ConnectionState.NO_INTERNET -> GlucoseRed
                    ConnectionState.IDLE -> TextMuted
                }
                Box(
                    modifier = Modifier
                        .size(10.dp)
                        .clip(CircleShape)
                        .background(dotColor)
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = state.statusMessage,
                    style = MaterialTheme.typography.bodyMedium,
                    color = TextMuted
                )
            }
            if (state.config.patientName.isNotBlank()) {
                Text(
                    text = state.config.patientName,
                    style = MaterialTheme.typography.labelMedium,
                    color = AccentCyan
                )
            }
        }

        // Quick Person Switcher when multiple LibreLinkUp sensors/persons exist
        if (state.patients.size > 1) {
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                state.patients.forEach { p ->
                    val snap = state.patientSnapshots[p.id]
                    val valSuffix = snap?.latestReading?.let { " · ${unit.formatValue(it.mgDl)}" }.orEmpty()
                    FilterChip(
                        selected = state.config.patientId == p.id,
                        onClick = { onSelectPatient(p.id) },
                        label = { Text("${p.displayName}$valSuffix") }
                    )
                }
            }
        }

        // Hero Glucose Card
        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(24.dp),
            colors = CardDefaults.cardColors(containerColor = SurfaceCard)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(20.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "FreeStyle Libre 3",
                        style = MaterialTheme.typography.labelLarge,
                        color = TextMuted
                    )
                    Text(
                        text = if (reading != null) {
                            "${reading.formattedAgeDe()} (${timeFmt.format(Date(reading.timestampMs))})"
                        } else {
                            "Keine Messdaten"
                        },
                        style = MaterialTheme.typography.labelMedium,
                        color = TextMuted
                    )
                }

                Spacer(Modifier.height(10.dp))

                // Centered Current Glucose Value + Trend + Unit
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.Bottom
                ) {
                    Text(
                        text = if (reading != null) unit.formatValue(reading.mgDl) else "---",
                        fontSize = 68.sp,
                        fontWeight = FontWeight.Bold,
                        color = valueColor,
                        textDecoration = if (reading?.isStale(staleMinutes = 10) == true) {
                            TextDecoration.LineThrough
                        } else {
                            TextDecoration.None
                        }
                    )
                    Spacer(Modifier.width(12.dp))
                    Column(modifier = Modifier.padding(bottom = 10.dp)) {
                        Text(
                            text = reading?.trend?.symbol ?: "",
                            fontSize = 36.sp,
                            fontWeight = FontWeight.Bold,
                            color = valueColor
                        )
                        Text(
                            text = unit.label,
                            style = MaterialTheme.typography.labelMedium,
                            color = TextMuted
                        )
                    }
                }

                Spacer(Modifier.height(6.dp))

                Column(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    val deltaText = "Delta: ${unit.formatDelta(reading?.deltaMgDl)} ${unit.label}"
                    val trendText = reading?.trend?.labelDe ?: "Warte auf Wert"
                    Text(
                        text = "$deltaText  ·  $trendText",
                        style = MaterialTheme.typography.bodyMedium,
                        textAlign = TextAlign.Center
                    )

                    if (reading != null && reading.sensorStartEpochSec > 0L) {
                        val daysRunning = ((System.currentTimeMillis() / 1000L - reading.sensorStartEpochSec) / 86_400L)
                            .coerceAtLeast(0L)
                        val daysLeft = (14L - daysRunning).coerceAtLeast(0L)
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = "Sensor-Laufzeit: Tag $daysRunning von 14 (noch ca. $daysLeft Tage)",
                            style = MaterialTheme.typography.bodySmall,
                            color = TextMuted,
                            textAlign = TextAlign.Center
                        )
                    }
                }

                HorizontalDivider(
                    modifier = Modifier.padding(vertical = 12.dp),
                    thickness = 1.dp,
                    color = TextMuted.copy(alpha = 0.22f)
                )

                // Single-row compact chart time range selector (24h / 12h / 6h / 3h / 1h)
                val selectedRangeHours = ChartTimeScale.normalizeRangeHours(state.config.chartRangeHours)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    ChartTimeScale.SUPPORTED_RANGE_HOURS.forEach { hours ->
                        CompactRangePill(
                            label = "$hours Std",
                            selected = selectedRangeHours == hours,
                            onClick = { onSelectChartRangeHours(hours) },
                            modifier = Modifier.weight(1f)
                        )
                    }
                }

                Spacer(Modifier.height(8.dp))

                // Interactive glucose trend chart with auto-scaled +/- 20 Y-axis and finger scrubbing
                GlucoseTrendChart(
                    state = state,
                    events = recentEvents,
                    rangeHours = selectedRangeHours,
                    modifier = Modifier.fillMaxWidth()
                )

                HorizontalDivider(
                    modifier = Modifier.padding(vertical = 12.dp),
                    thickness = 1.dp,
                    color = TextMuted.copy(alpha = 0.22f)
                )

                FilledTonalButton(
                    onClick = { showAddEventDialog = true },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("+ Mahlzeit / Getränk / Aktivität eintragen")
                }

                Spacer(Modifier.height(8.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Button(
                        onClick = onRefreshNow,
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("Aktualisieren")
                    }
                    FilledTonalButton(
                        onClick = onPushToWatch,
                        enabled = reading != null,
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("An Watch senden")
                    }
                }

                Spacer(Modifier.height(8.dp))

                OutlinedButton(
                    onClick = onToggleSnooze,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        if (state.isSnoozed()) {
                            "Alarm-Pause aktiv bis ${timeFmt.format(Date(state.snoozeUntilMs))} (Tippen zum Beenden)"
                        } else {
                            "Alarme für 30 Min pausieren"
                        }
                    )
                }
            }
        }

        // Background Live Service Card
        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(20.dp),
            colors = CardDefaults.cardColors(containerColor = SurfaceCard)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Live-Überwachung & Statusleiste",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = "Zeigt den Blutzucker direkt in der Statusleiste und aktualisiert Widgets alle ${state.config.pollIntervalMinutes} Min – ohne Libre 3 App zu öffnen.",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextMuted
                    )
                }
                Spacer(Modifier.width(12.dp))
                Switch(
                    checked = state.config.serviceEnabled,
                    onCheckedChange = onToggleService
                )
            }
        }

        // Quick Widget Pinning Card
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
                    text = "Android-Widgets für den Startbildschirm",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    text = "Du kannst für jede Person / jeden Sensor ein eigenes Widget platzieren – der Name steht oben in kleiner Schrift im Widget.",
                    style = MaterialTheme.typography.bodySmall,
                    color = TextMuted
                )
                if (state.patients.size > 1) {
                    HorizontalDivider(
                        thickness = 1.dp,
                        color = TextMuted.copy(alpha = 0.22f)
                    )
                    Text(
                        text = "Quelle für neues Widget:",
                        style = MaterialTheme.typography.labelMedium,
                        color = AccentCyan
                    )
                    FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        FilterChip(
                            selected = widgetPinPatientId.isBlank(),
                            onClick = { widgetPinPatientId = "" },
                            label = { Text("Aktiv (Auto)") }
                        )
                        state.patients.forEach { p ->
                            FilterChip(
                                selected = widgetPinPatientId == p.id,
                                onClick = { widgetPinPatientId = p.id },
                                label = { Text(p.displayName) }
                            )
                        }
                    }
                }
                HorizontalDivider(
                    thickness = 1.dp,
                    color = TextMuted.copy(alpha = 0.22f)
                )
                Text(
                    text = "Verlauf-Widget Zeitraum (1–24 Std):",
                    style = MaterialTheme.typography.labelMedium,
                    color = AccentCyan
                )
                val selectedWidgetRange = ChartTimeScale.normalizeWidgetRangeHours(state.config.widgetChartRangeHours)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    ChartTimeScale.WIDGET_RANGE_HOURS.forEach { hours ->
                        CompactRangePill(
                            label = "${hours}h",
                            selected = selectedWidgetRange == hours,
                            onClick = { onSelectWidgetChartRangeHours(hours) },
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
                HorizontalDivider(
                    thickness = 1.dp,
                    color = TextMuted.copy(alpha = 0.22f)
                )
                Button(
                    onClick = { onPinSeniorWidget(widgetPinPatientId.ifBlank { null }) },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Riesen-Zahl Widget (Extra groß, ohne Einheit)")
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    FilledTonalButton(
                        onClick = { onPinCompactWidget(widgetPinPatientId.ifBlank { null }) },
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("Kompakt (2×1)")
                    }
                    FilledTonalButton(
                        onClick = { onPinGraphWidget(widgetPinPatientId.ifBlank { null }) },
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("Verlauf (4×2)")
                    }
                }
            }
        }

        // Onboarding / Demo Helper Card if not connected yet
        if (state.config.effectiveAccounts().isEmpty()) {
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
                        text = "Schnellstart",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = "Verbinde dein LibreLinkUp-Konto für echte Libre 3 Live-Daten oder lade Demo-Daten, um Widget und Smartwatch-Alarme sofort zu testen.",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextMuted
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Button(
                            onClick = onOpenSetup,
                            modifier = Modifier.weight(1f)
                        ) {
                            Text("Libre 3 einrichten")
                        }
                        OutlinedButton(
                            onClick = onStartDemo,
                            modifier = Modifier.weight(1f),
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = AccentCyan)
                        ) {
                            Text("Demo laden")
                        }
                    }
                }
            }
        }

        Spacer(Modifier.height(12.dp))
    }
}

@Composable
private fun GlucoseTrendChart(
    state: AppState,
    events: List<CareEvent>,
    rangeHours: Int,
    modifier: Modifier = Modifier
) {
    val now = System.currentTimeMillis()
    val safeHours = ChartTimeScale.normalizeRangeHours(rangeHours)
    val windowMs = safeHours * 60L * 60L * 1000L
    val maxPanMs = (ChartTimeScale.WINDOW_24H_MS - windowMs).coerceAtLeast(0L)

    var panOffsetMs by remember(safeHours) { mutableLongStateOf(0L) }
    val clampedPanMs = panOffsetMs.coerceIn(0L, maxPanMs)
    val endMs = now - clampedPanMs
    val startMs = endMs - windowMs
    val points = state.history
        .filter { it.timestampMs in startMs..endMs }
        .sortedBy { it.timestampMs }
    val visibleEvents = remember(events, startMs, endMs) {
        events.filter { it.endTimestampMs >= startMs && it.timestampMs <= endMs }
    }
    val thresholds = state.config.alarms
    val unit = state.config.unit

    var scrubbedPoint by remember(safeHours, clampedPanMs, state.history.size) {
        mutableStateOf<GlucosePoint?>(null)
    }
    var canvasWidthPx by remember { mutableStateOf(1f) }
    val density = LocalDensity.current
    val padLeftPx = with(density) { 34.dp.toPx() }
    val padRightPx = with(density) { 8.dp.toPx() }

    fun selectPointAtX(xPx: Float) {
        if (points.isEmpty()) return
        val plotLeft = padLeftPx
        val plotRight = (canvasWidthPx - padRightPx).coerceAtLeast(plotLeft + 40f)
        val plotW = (plotRight - plotLeft).coerceAtLeast(1f)
        val ratio = ((xPx - plotLeft) / plotW).coerceIn(0f, 1f)
        val targetTs = startMs + (ratio * windowMs).toLong()
        scrubbedPoint = points.minByOrNull { abs(it.timestampMs - targetTs) }
    }

    val scrubFmt = remember { SimpleDateFormat("dd.MM. HH:mm", Locale.GERMANY) }

    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        // Interactive readout + optional time window scroll bar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(10.dp))
                .background(SurfaceElevated)
                .padding(horizontal = 10.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            val active = scrubbedPoint
            if (active != null) {
                val ptColor = when {
                    active.mgDl <= thresholds.veryLowMgDl || active.mgDl >= thresholds.veryHighMgDl -> GlucoseRed
                    active.mgDl <= thresholds.lowMgDl || active.mgDl >= thresholds.highMgDl -> GlucoseAmber
                    else -> GlucoseGreen
                }
                Text(
                    text = "${scrubFmt.format(Date(active.timestampMs))}: ${unit.formatValue(active.mgDl)} ${unit.label}",
                    style = MaterialTheme.typography.bodySmall,
                    fontWeight = FontWeight.Bold,
                    color = ptColor,
                    modifier = Modifier.weight(1f)
                )
            } else {
                Text(
                    text = "Finger auf Kurve ziehen: Zeit & Wert prüfen",
                    style = MaterialTheme.typography.bodySmall,
                    color = TextMuted,
                    modifier = Modifier.weight(1f)
                )
            }

            if (maxPanMs > 0L) {
                val stepMs = (windowMs / 2L).coerceAtLeast(30 * 60_000L)
                Row(
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OutlinedButton(
                        onClick = { panOffsetMs = (clampedPanMs + stepMs).coerceAtMost(maxPanMs) },
                        enabled = clampedPanMs < maxPanMs,
                        contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                        modifier = Modifier.height(28.dp)
                    ) {
                        Text("◀", fontSize = 11.sp)
                    }
                    if (clampedPanMs > 0L) {
                        OutlinedButton(
                            onClick = {
                                panOffsetMs = 0L
                                scrubbedPoint = null
                            },
                            contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                            modifier = Modifier.height(28.dp)
                        ) {
                            Text("Live", fontSize = 11.sp)
                        }
                    }
                    OutlinedButton(
                        onClick = { panOffsetMs = (clampedPanMs - stepMs).coerceAtLeast(0L) },
                        enabled = clampedPanMs > 0L,
                        contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                        modifier = Modifier.height(28.dp)
                    ) {
                        Text("▶", fontSize = 11.sp)
                    }
                }
            } else if (active != null) {
                OutlinedButton(
                    onClick = { scrubbedPoint = null },
                    contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                    modifier = Modifier.height(28.dp)
                ) {
                    Text("✕", fontSize = 11.sp)
                }
            }
        }

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(192.dp)
                .clip(RoundedCornerShape(16.dp))
                .background(SurfaceElevated)
                .padding(horizontal = 8.dp, vertical = 8.dp),
            contentAlignment = Alignment.Center
        ) {
            if (points.isEmpty()) {
                Text(
                    text = "$safeHours-Stunden-Verlauf erscheint nach dem ersten Abruf",
                    style = MaterialTheme.typography.bodySmall,
                    color = TextMuted
                )
                return@Box
            }

            Canvas(
                modifier = Modifier
                    .fillMaxSize()
                    .pointerInput(points, startMs, windowMs) {
                        detectTapGestures { offset ->
                            canvasWidthPx = size.width.toFloat()
                            selectPointAtX(offset.x)
                        }
                    }
                    .pointerInput(points, startMs, windowMs) {
                        detectHorizontalDragGestures { change, _ ->
                            canvasWidthPx = size.width.toFloat()
                            change.consume()
                            selectPointAtX(change.position.x)
                        }
                    }
            ) {
                canvasWidthPx = size.width
                val padLeft = padLeftPx
                val padRight = padRightPx
                val padTop = 10.dp.toPx()
                val padBottom = 20.dp.toPx()
                val plotLeft = padLeft
                val plotRight = (size.width - padRight).coerceAtLeast(plotLeft + 40f)
                val plotW = plotRight - plotLeft
                val chartH = (size.height - padTop - padBottom).coerceAtLeast(50f)
                val axisBottomY = padTop + chartH

                val (minVal, maxVal) = ChartTimeScale.computeAutoYBounds(points, paddingMgDl = 20f)
                val yTicks = ChartTimeScale.computeAutoYTicks(minVal, maxVal)

                fun yFor(v: Float): Float {
                    val r = ((v - minVal) / (maxVal - minVal)).coerceIn(0f, 1f)
                    return padTop + chartH * (1f - r)
                }

                fun xFor(ts: Long): Float {
                    val r = ((ts - startMs).toFloat() / windowMs.toFloat()).coerceIn(0f, 1f)
                    return plotLeft + plotW * r
                }

                val yHigh = yFor(thresholds.highMgDl.toFloat())
                val yLow = yFor(thresholds.lowMgDl.toFloat())

                // Draw sleep / activity / meal overlays
                val emojiPaint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
                    textSize = 10.5.sp.toPx()
                    textAlign = android.graphics.Paint.Align.CENTER
                }
                for (ev in visibleEvents) {
                    val x1 = xFor(ev.timestampMs)
                    val x2 = xFor(ev.endTimestampMs)
                    when (ev.template.category) {
                        CareEventCategory.SLEEP -> {
                            drawRect(
                                color = Color(0xFF818CF8).copy(alpha = 0.18f),
                                topLeft = Offset(x1, padTop),
                                size = androidx.compose.ui.geometry.Size((x2 - x1).coerceAtLeast(4.dp.toPx()), chartH)
                            )
                        }
                        CareEventCategory.ACTIVITY -> {
                            if (ev.template != com.libreglance.app.model.CareEventTemplate.DAILY_STEPS) {
                                drawRect(
                                    color = AccentCyan.copy(alpha = 0.16f),
                                    topLeft = Offset(x1, padTop),
                                    size = androidx.compose.ui.geometry.Size((x2 - x1).coerceAtLeast(3.dp.toPx()), chartH)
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
                                Color(0xFFA855F7).copy(alpha = 0.65f)
                            } else {
                                GlucoseAmber.copy(alpha = 0.5f)
                            }
                            drawLine(
                                color = markerColor,
                                start = Offset(x1, padTop + 11.dp.toPx()),
                                end = Offset(x1, axisBottomY),
                                strokeWidth = 1.5f,
                                pathEffect = PathEffect.dashPathEffect(floatArrayOf(6f, 6f), 0f)
                            )
                            drawContext.canvas.nativeCanvas.drawText(
                                ev.template.emoji,
                                x1.coerceIn(plotLeft + 8f, plotRight - 8f),
                                padTop + 9.dp.toPx(),
                                emojiPaint
                            )
                        }
                    }
                }

                // Target band (only portion overlapping auto-scaled [minVal, maxVal])
                val bandTop = yHigh.coerceIn(padTop, axisBottomY)
                val bandBottom = yLow.coerceIn(padTop, axisBottomY)
                if (bandBottom > bandTop) {
                    drawRect(
                        color = GlucoseGreen.copy(alpha = 0.14f),
                        topLeft = Offset(plotLeft, bandTop),
                        size = androidx.compose.ui.geometry.Size(plotW, bandBottom - bandTop)
                    )
                }

                // Y-axis spine + auto-scaled reference ticks
                drawLine(
                    color = TextMuted.copy(alpha = 0.3f),
                    start = Offset(plotLeft, padTop),
                    end = Offset(plotLeft, axisBottomY),
                    strokeWidth = 1.5f
                )
                val yLabelPaint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
                    color = 0xFF94A3B8.toInt()
                    textSize = 10.sp.toPx()
                    textAlign = android.graphics.Paint.Align.RIGHT
                }
                val yFontOffset = (yLabelPaint.descent() - yLabelPaint.ascent()) / 2f - yLabelPaint.descent()
                for (tickMgDl in yTicks) {
                    val ty = yFor(tickMgDl.toFloat())
                    val gridColor = when {
                        tickMgDl >= thresholds.veryHighMgDl || tickMgDl <= thresholds.veryLowMgDl -> GlucoseRed.copy(alpha = 0.25f)
                        tickMgDl >= thresholds.highMgDl || tickMgDl <= thresholds.lowMgDl -> GlucoseAmber.copy(alpha = 0.28f)
                        else -> TextMuted.copy(alpha = 0.22f)
                    }
                    drawLine(
                        color = gridColor,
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

                // Dynamic X-axis vertical grid lines + time labels matching selected range
                val ticks = ChartTimeScale.computeTicksForRangeHours(startMs, endMs, safeHours)
                val xLabelPaint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
                    color = 0xFF94A3B8.toInt()
                    textSize = 10.sp.toPx()
                    textAlign = android.graphics.Paint.Align.CENTER
                }
                val edgeMargin = 14.dp.toPx()
                val minLabelGap = 36.dp.toPx()
                var lastLabelX = Float.NEGATIVE_INFINITY
                drawLine(
                    color = TextMuted.copy(alpha = 0.3f),
                    start = Offset(plotLeft, axisBottomY),
                    end = Offset(plotRight, axisBottomY),
                    strokeWidth = 1.5f
                )
                for (tickMs in ticks) {
                    val tx = xFor(tickMs)
                    drawLine(
                        color = TextMuted.copy(alpha = 0.16f),
                        start = Offset(tx, padTop),
                        end = Offset(tx, axisBottomY + 3.dp.toPx()),
                        strokeWidth = 1.5f
                    )
                    val lx = tx.coerceIn(plotLeft + edgeMargin, plotRight - edgeMargin)
                    if (lx - lastLabelX >= minLabelGap) {
                        drawContext.canvas.nativeCanvas.drawText(
                            ChartTimeScale.formatTickHour(tickMs),
                            lx,
                            size.height - 2.dp.toPx(),
                            xLabelPaint
                        )
                        lastLabelX = lx
                    }
                }

                val dash = PathEffect.dashPathEffect(floatArrayOf(12f, 10f), 0f)
                if (thresholds.highMgDl.toFloat() in minVal..maxVal) {
                    drawLine(
                        color = GlucoseAmber.copy(alpha = 0.6f),
                        start = Offset(plotLeft, yHigh),
                        end = Offset(plotRight, yHigh),
                        strokeWidth = 2f,
                        pathEffect = dash
                    )
                }
                if (thresholds.lowMgDl.toFloat() in minVal..maxVal) {
                    drawLine(
                        color = GlucoseRed.copy(alpha = 0.6f),
                        start = Offset(plotLeft, yLow),
                        end = Offset(plotRight, yLow),
                        strokeWidth = 2f,
                        pathEffect = dash
                    )
                }

                val path = Path()
                var prevTs = Long.MIN_VALUE
                points.forEachIndexed { i, pt ->
                    val x = xFor(pt.timestampMs)
                    val y = yFor(pt.mgDl.toFloat())
                    if (i == 0 || (pt.timestampMs - prevTs) > ChartTimeScale.GAP_BREAK_MS) {
                        path.moveTo(x, y)
                    } else {
                        path.lineTo(x, y)
                    }
                    prevTs = pt.timestampMs
                }
                drawPath(
                    path = path,
                    color = AccentCyan,
                    style = Stroke(width = 4.5f, cap = StrokeCap.Round)
                )

                var lastDotX = Float.NEGATIVE_INFINITY
                val minDotGap = 6.dp.toPx()
                points.forEachIndexed { idx, pt ->
                    val x = xFor(pt.timestampMs)
                    val isLast = idx == points.lastIndex
                    if (!isLast && (x - lastDotX) < minDotGap) return@forEachIndexed
                    lastDotX = x
                    val ptColor = when {
                        pt.mgDl <= thresholds.veryLowMgDl || pt.mgDl >= thresholds.veryHighMgDl -> GlucoseRed
                        pt.mgDl <= thresholds.lowMgDl || pt.mgDl >= thresholds.highMgDl -> GlucoseAmber
                        else -> GlucoseGreen
                    }
                    val radius = if (isLast) 8f else 3.5f
                    drawCircle(
                        color = ptColor,
                        radius = radius,
                        center = Offset(x, yFor(pt.mgDl.toFloat()))
                    )
                }

                // Crosshair & highlighted dot for finger-scrubbed point
                val active = scrubbedPoint
                if (active != null) {
                    val sx = xFor(active.timestampMs)
                    val sy = yFor(active.mgDl.toFloat())
                    drawLine(
                        color = Color.White.copy(alpha = 0.7f),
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
private fun CompactRangePill(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier
            .height(30.dp)
            .clip(RoundedCornerShape(10.dp))
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(10.dp),
        color = if (selected) AccentCyan.copy(alpha = 0.22f) else SurfaceElevated,
        border = BorderStroke(
            width = 1.dp,
            color = if (selected) AccentCyan else TextMuted.copy(alpha = 0.3f)
        )
    ) {
        Box(contentAlignment = Alignment.Center, modifier = Modifier.fillMaxSize()) {
            Text(
                text = label,
                fontSize = 11.sp,
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                color = if (selected) AccentCyan else TextMuted,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Clip
            )
        }
    }
}
