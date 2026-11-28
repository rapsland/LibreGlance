package com.libreglance.app.ui

import android.appwidget.AppWidgetManager
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.libreglance.app.LibreGlanceApp
import com.libreglance.app.model.ChartTimeScale
import com.libreglance.app.ui.theme.AccentCyan
import com.libreglance.app.ui.theme.BgDark
import com.libreglance.app.ui.theme.LibreGlanceTheme
import com.libreglance.app.ui.theme.SurfaceCard
import com.libreglance.app.ui.theme.SurfaceElevated
import com.libreglance.app.ui.theme.TextMuted
import com.libreglance.app.widget.GraphGlucoseWidget
import com.libreglance.app.widget.WidgetUpdater

class WidgetConfigActivity : ComponentActivity() {

    private var appWidgetId: Int = AppWidgetManager.INVALID_APPWIDGET_ID

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setResult(RESULT_CANCELED)

        appWidgetId = intent?.extras?.getInt(
            AppWidgetManager.EXTRA_APPWIDGET_ID,
            AppWidgetManager.INVALID_APPWIDGET_ID
        ) ?: AppWidgetManager.INVALID_APPWIDGET_ID

        if (appWidgetId == AppWidgetManager.INVALID_APPWIDGET_ID) {
            finish()
            return
        }

        enableEdgeToEdge()
        val store = LibreGlanceApp.instance.store
        val initialPatientId = if (store.hasWidgetBinding(appWidgetId)) {
            store.getWidgetPatientId(appWidgetId)
        } else {
            store.consumePendingPinPatientId() ?: ""
        }
        val providerClass = AppWidgetManager.getInstance(this).getAppWidgetInfo(appWidgetId)?.provider?.className
        val isGraphWidget = providerClass == null || providerClass == GraphGlucoseWidget::class.java.name
        val initialRangeHours = if (store.hasWidgetRangeBinding(appWidgetId)) {
            store.getWidgetChartRangeHours(appWidgetId)
        } else {
            store.consumePendingPinChartRangeHours() ?: store.currentState().config.widgetChartRangeHours
        }

        setContent {
            LibreGlanceTheme {
                WidgetConfigScreen(
                    initialPatientId = initialPatientId,
                    showRangeSelector = isGraphWidget,
                    initialRangeHours = initialRangeHours,
                    onConfirm = { chosenPatientId, chosenRangeHours ->
                        store.setWidgetPatientId(appWidgetId, chosenPatientId)
                        if (isGraphWidget) {
                            store.setWidgetChartRangeHours(appWidgetId, chosenRangeHours)
                        }
                        WidgetUpdater.updateWidgetById(this, appWidgetId)
                        val result = Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, appWidgetId)
                        setResult(RESULT_OK, result)
                        finish()
                    },
                    onCancel = { finish() }
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun WidgetConfigScreen(
    initialPatientId: String,
    showRangeSelector: Boolean,
    initialRangeHours: Int,
    onConfirm: (String, Int) -> Unit,
    onCancel: () -> Unit
) {
    val store = LibreGlanceApp.instance.store
    val state by store.state.collectAsState()
    val unit = state.config.unit
    var selectedPatientId by remember { mutableStateOf(initialPatientId) }
    var selectedRangeHours by remember { mutableStateOf(ChartTimeScale.normalizeWidgetRangeHours(initialRangeHours)) }

    Scaffold(
        containerColor = BgDark,
        topBar = {
            CenterAlignedTopAppBar(
                title = { Text("Widget-Quelle wählen", fontWeight = FontWeight.Bold) },
                colors = TopAppBarDefaults.centerAlignedTopAppBarColors(containerColor = BgDark)
            )
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                text = "Wähle den Sensor / die Person für dieses Widget. Du kannst mehrere Widgets für verschiedene Personen auf dem Startbildschirm platzieren – der Name erscheint oben im Widget.",
                style = MaterialTheme.typography.bodyMedium,
                color = TextMuted
            )

            PatientOptionCard(
                title = "Aktiver Sensor (Standard)",
                subtitle = if (state.config.patientName.isNotBlank()) {
                    "Folgt automatisch dem aktiven Profil (aktuell: ${state.config.patientName})"
                } else {
                    "Folgt automatisch dem aktiven Profil in der App"
                },
                trailingValue = state.latestReading?.let { "${unit.formatValue(it.mgDl)} ${it.trend.symbol}" },
                trailingColor = Color(state.classifyColorArgb()),
                selected = selectedPatientId.isBlank(),
                onClick = { selectedPatientId = "" }
            )

            state.patients.forEach { patient ->
                val snap = state.patientSnapshots[patient.id]
                val reading = snap?.latestReading
                val subtitle = when {
                    reading != null -> "${reading.formattedAgeDe()} · ${reading.trend.labelDe}"
                    else -> "Sensor / Person über LibreLinkUp"
                }
                val valueText = reading?.let { "${unit.formatValue(it.mgDl)} ${it.trend.symbol}" }
                val valueColor = snap?.let { Color(it.classifyColorArgb(state.config.alarms)) } ?: TextMuted

                PatientOptionCard(
                    title = patient.displayName,
                    subtitle = subtitle,
                    trailingValue = valueText,
                    trailingColor = valueColor,
                    selected = selectedPatientId == patient.id,
                    onClick = { selectedPatientId = patient.id }
                )
            }

            if (state.patients.isEmpty()) {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = SurfaceElevated)
                ) {
                    Text(
                        text = "Noch keine Personen geladen. Verbinde dein LibreLinkUp-Konto im Tab \"Libre 3\" oder starte den Demo-Modus – das Widget aktualisiert sich anschließend automatisch.",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextMuted,
                        modifier = Modifier.padding(14.dp)
                    )
                }
            }

            if (showRangeSelector) {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(18.dp),
                    colors = CardDefaults.cardColors(containerColor = SurfaceCard)
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = "Verlaufs-Zeitraum für dieses Widget",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = AccentCyan
                        )
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            ChartTimeScale.WIDGET_RANGE_HOURS.forEach { hours ->
                                FilterChip(
                                    selected = selectedRangeHours == hours,
                                    onClick = { selectedRangeHours = hours },
                                    label = { Text("$hours Std") }
                                )
                            }
                        }
                    }
                }
            }

            Spacer(Modifier.height(8.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedButton(
                    onClick = onCancel,
                    modifier = Modifier.weight(1f)
                ) {
                    Text("Abbrechen")
                }
                Button(
                    onClick = { onConfirm(selectedPatientId, selectedRangeHours) },
                    modifier = Modifier.weight(1f)
                ) {
                    Text("Übernehmen")
                }
            }
        }
    }
}

@Composable
private fun PatientOptionCard(
    title: String,
    subtitle: String,
    trailingValue: String?,
    trailingColor: Color,
    selected: Boolean,
    onClick: () -> Unit
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(
            containerColor = if (selected) SurfaceElevated else SurfaceCard
        ),
        border = if (selected) BorderStroke(1.5.dp, AccentCyan) else null
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            RadioButton(selected = selected, onClick = onClick)
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = TextMuted
                )
            }
            if (!trailingValue.isNullOrBlank()) {
                Text(
                    text = trailingValue,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = trailingColor
                )
            }
        }
    }
}
