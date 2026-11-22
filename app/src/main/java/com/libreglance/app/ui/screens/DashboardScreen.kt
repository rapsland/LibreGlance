package com.libreglance.app.ui.screens

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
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
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.libreglance.app.model.AppState
import com.libreglance.app.model.ChartTimeScale
import com.libreglance.app.model.ConnectionState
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
import kotlin.math.max
import kotlin.math.min

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun DashboardScreen(
    state: AppState,
    onRefreshNow: () -> Unit,
    onToggleService: (Boolean) -> Unit,
    onToggleSnooze: () -> Unit,
    onPushToWatch: () -> Unit,
    onSelectPatient: (String) -> Unit,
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

                Row(
                    verticalAlignment = Alignment.Bottom,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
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

                Spacer(Modifier.height(8.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    val deltaText = "Delta: ${unit.formatDelta(reading?.deltaMgDl)} ${unit.label}"
                    val trendText = reading?.trend?.labelDe ?: "Warte auf Wert"
                    Text(text = "$deltaText  ·  $trendText", style = MaterialTheme.typography.bodyMedium)
                }

                if (reading != null && reading.sensorStartEpochSec > 0L) {
                    val daysRunning = ((System.currentTimeMillis() / 1000L - reading.sensorStartEpochSec) / 86_400L)
                        .coerceAtLeast(0L)
                    val daysLeft = (14L - daysRunning).coerceAtLeast(0L)
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = "Sensor-Laufzeit: Tag $daysRunning von 14 (noch ca. $daysLeft Tage)",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextMuted
                    )
                }

                Spacer(Modifier.height(16.dp))

                // 24-hour Sparkline Canvas with 3-hour time axis
                GlucoseTrendChart(
                    state = state,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(168.dp)
                        .clip(RoundedCornerShape(16.dp))
                        .background(SurfaceElevated)
                        .padding(horizontal = 10.dp, vertical = 8.dp)
                )

                Spacer(Modifier.height(14.dp))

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
    modifier: Modifier = Modifier
) {
    val now = System.currentTimeMillis()
    val windowMs = ChartTimeScale.WINDOW_24H_MS
    val startMs = now - windowMs
    val points = state.history.filter { it.timestampMs >= startMs }.sortedBy { it.timestampMs }
    val thresholds = state.config.alarms

    Box(modifier = modifier, contentAlignment = Alignment.Center) {
        if (points.isEmpty()) {
            Text(
                text = "24-Stunden-Verlauf erscheint nach dem ersten Abruf",
                style = MaterialTheme.typography.bodySmall,
                color = TextMuted
            )
            return@Box
        }

        Canvas(modifier = Modifier.fillMaxSize()) {
            val axisBottomPad = 20.dp.toPx()
            val chartH = (size.height - axisBottomPad).coerceAtLeast(40f)
            val minVal = min(50f, (points.minOf { it.mgDl }).toFloat() - 10f)
            val maxVal = max(240f, (points.maxOf { it.mgDl }).toFloat() + 15f)

            fun yFor(v: Float): Float {
                val r = ((v - minVal) / (maxVal - minVal)).coerceIn(0f, 1f)
                return chartH * (1f - r)
            }

            fun xFor(ts: Long): Float {
                val r = ((ts - startMs).toFloat() / windowMs.toFloat()).coerceIn(0f, 1f)
                return size.width * r
            }

            val yHigh = yFor(thresholds.highMgDl.toFloat())
            val yLow = yFor(thresholds.lowMgDl.toFloat())

            // Target band
            drawRect(
                color = GlucoseGreen.copy(alpha = 0.14f),
                topLeft = Offset(0f, yHigh),
                size = androidx.compose.ui.geometry.Size(size.width, (yLow - yHigh).coerceAtLeast(1f))
            )

            // 3-hour vertical grid lines + time labels
            val ticks = ChartTimeScale.computeThreeHourTicks(startMs, now)
            val labelPaint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
                color = 0xFF94A3B8.toInt()
                textSize = 10.sp.toPx()
                textAlign = android.graphics.Paint.Align.CENTER
            }
            val edgeMargin = 16.dp.toPx()
            val minLabelGap = 36.dp.toPx()
            var lastLabelX = Float.NEGATIVE_INFINITY
            drawLine(
                color = TextMuted.copy(alpha = 0.3f),
                start = Offset(0f, chartH),
                end = Offset(size.width, chartH),
                strokeWidth = 1.5f
            )
            for (tickMs in ticks) {
                val tx = xFor(tickMs)
                drawLine(
                    color = TextMuted.copy(alpha = 0.18f),
                    start = Offset(tx, 0f),
                    end = Offset(tx, chartH + 3.dp.toPx()),
                    strokeWidth = 1.5f
                )
                val lx = tx.coerceIn(edgeMargin, size.width - edgeMargin)
                if (lx - lastLabelX >= minLabelGap) {
                    drawContext.canvas.nativeCanvas.drawText(
                        ChartTimeScale.formatTickHour(tickMs),
                        lx,
                        size.height - 2.dp.toPx(),
                        labelPaint
                    )
                    lastLabelX = lx
                }
            }

            val dash = PathEffect.dashPathEffect(floatArrayOf(12f, 10f), 0f)
            drawLine(
                color = GlucoseAmber.copy(alpha = 0.6f),
                start = Offset(0f, yHigh),
                end = Offset(size.width, yHigh),
                strokeWidth = 2f,
                pathEffect = dash
            )
            drawLine(
                color = GlucoseRed.copy(alpha = 0.6f),
                start = Offset(0f, yLow),
                end = Offset(size.width, yLow),
                strokeWidth = 2f,
                pathEffect = dash
            )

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
        }
    }
}
