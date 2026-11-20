package com.libreglance.app.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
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
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.libreglance.app.model.AlarmThresholds
import com.libreglance.app.model.AppState
import com.libreglance.app.model.WatchDisplayStyle
import com.libreglance.app.ui.theme.AccentCyan
import com.libreglance.app.ui.theme.GlucoseAmber
import com.libreglance.app.ui.theme.GlucoseRed
import com.libreglance.app.ui.theme.SurfaceCard
import com.libreglance.app.ui.theme.SurfaceElevated
import com.libreglance.app.ui.theme.TextMuted
import kotlin.math.roundToInt

@Composable
fun WatchAlarmScreen(
    state: AppState,
    isBatteryOptimizationIgnored: Boolean,
    canScheduleExactAlarms: Boolean,
    onUpdateAlarms: ((AlarmThresholds) -> AlarmThresholds) -> Unit,
    onSendTestLowAlarm: () -> Unit,
    onSendTestHighAlarm: () -> Unit,
    onPushCurrentToWatch: () -> Unit,
    onOpenMiFitness: () -> Unit,
    onOpenNotificationSettings: () -> Unit,
    onRequestBatteryOptimization: () -> Unit,
    onRequestExactAlarmPermission: () -> Unit
) {
    val alarms = state.config.alarms
    val unit = state.config.unit

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // Redmi Watch 5 Compatibility Card
        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(22.dp),
            colors = CardDefaults.cardColors(containerColor = SurfaceElevated)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = "Redmi Watch 5 & Handy-Alarme",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = AccentCyan
                )
                Text(
                    text = "WICHTIG – Einmalig in Mi Fitness freischalten:\n" +
                        "• DE: Mi Fitness → Gerät (Redmi Watch 5) → Benachrichtigungen und Anrufe → App-Benachrichtigungen → \"LibreGlance\" EIN.\n" +
                        "• TR: Mi Fitness → Cihaz → Bildirimler ve aramalar → Uygulama bildirimleri → \"LibreGlance\" AÇ.\n" +
                        "• Tipp beim Testen: In Mi Fitness \"Nur bei gesperrtem Bildschirm / Yalnızca kilitliyken\" ausschalten, sonst kommen Tests bei entsperrtem Handy nicht auf der Uhr an.\n" +
                        "• Die stille Live-Statusleiste bleibt lokal auf dem Handy – nur echte Alarme & manuelle Wert-Pushes vibrieren auf der Redmi Watch 5.",
                    style = MaterialTheme.typography.bodySmall,
                    color = TextMuted
                )
                Text(
                    text = "Zahlen-Stil auf Redmi Watch 5 (ohne Einheit)",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    WatchDisplayStyle.entries.forEach { style ->
                        FilterChip(
                            selected = alarms.watchDisplayStyle == style,
                            onClick = { onUpdateAlarms { it.copy(watchDisplayStyle = style) } },
                            label = {
                                Text(
                                    text = when (style) {
                                        WatchDisplayStyle.EMOJI_TILES -> "1️⃣2️⃣8️⃣"
                                        WatchDisplayStyle.WIDE -> "１２８"
                                        WatchDisplayStyle.PLAIN -> "128"
                                    }
                                )
                            }
                        )
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Button(
                        onClick = onSendTestLowAlarm,
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("Test Niedrig")
                    }
                    Button(
                        onClick = onSendTestHighAlarm,
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("Test Hoch")
                    }
                }
                FilledTonalButton(
                    onClick = onPushCurrentToWatch,
                    enabled = state.latestReading != null,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Aktuellen Wert an Watch senden")
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(
                        onClick = onOpenMiFitness,
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("Mi Fitness öffnen")
                    }
                    OutlinedButton(
                        onClick = onOpenNotificationSettings,
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("Alarm-Kanäle")
                    }
                }
                OutlinedButton(
                    onClick = onRequestBatteryOptimization,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        if (isBatteryOptimizationIgnored) {
                            "✓ Akku-Optimierung ausgenommen (Aktiv)"
                        } else {
                            "⚠️ Akku-Optimierung ausnehmen (Wichtig für 24/7)"
                        }
                    )
                }
                OutlinedButton(
                    onClick = onRequestExactAlarmPermission,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        if (canScheduleExactAlarms) {
                            "✓ Doze-Wakeup / Exakte Alarme (Aktiv)"
                        } else {
                            "⚠️ Exakte Alarme erlauben (Samsung Tiefschlaf-Schutz)"
                        }
                    )
                }
            }
        }

        // Master switches
        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(20.dp),
            colors = CardDefaults.cardColors(containerColor = SurfaceCard)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                ToggleRow(
                    title = "Blutzucker-Alarme aktiv",
                    subtitle = "Warnt bei Unterzuckerung, Überzuckerung und Signalverlust.",
                    checked = alarms.enabled,
                    onCheckedChange = { enabled -> onUpdateAlarms { it.copy(enabled = enabled) } }
                )
                ToggleRow(
                    title = "An Redmi Watch 5 spiegeln",
                    subtitle = "Erlaubt Mi Fitness die sofortige Weiterleitung der Alarme auf die Uhr.",
                    checked = alarms.watchForwardingEnabled,
                    onCheckedChange = { enabled -> onUpdateAlarms { it.copy(watchForwardingEnabled = enabled) } }
                )
                ToggleRow(
                    title = "Schnell fallend / steigend (↓↓ / ↑↑)",
                    subtitle = "Zusätzliche Warnung bei rascher Blutzuckeränderung.",
                    checked = alarms.fastTrendAlert,
                    onCheckedChange = { enabled -> onUpdateAlarms { it.copy(fastTrendAlert = enabled) } }
                )
            }
        }

        // Threshold sliders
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
                    text = "Alarm-Grenzwerte",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold
                )

                ThresholdSlider(
                    label = "Sehr niedrig (Dringend)",
                    valueText = "${unit.formatValue(alarms.veryLowMgDl)} ${unit.label}",
                    value = alarms.veryLowMgDl.toFloat(),
                    range = 45f..70f,
                    accent = GlucoseRed,
                    onValueChange = { v ->
                        val newVal = v.roundToInt()
                        onUpdateAlarms {
                            it.copy(
                                veryLowMgDl = newVal,
                                lowMgDl = maxOf(it.lowMgDl, newVal + 5)
                            )
                        }
                    }
                )

                ThresholdSlider(
                    label = "Niedrig",
                    valueText = "${unit.formatValue(alarms.lowMgDl)} ${unit.label}",
                    value = alarms.lowMgDl.toFloat(),
                    range = 55f..100f,
                    accent = GlucoseAmber,
                    onValueChange = { v ->
                        val newVal = v.roundToInt()
                        onUpdateAlarms {
                            it.copy(
                                lowMgDl = newVal,
                                veryLowMgDl = minOf(it.veryLowMgDl, newVal - 5)
                            )
                        }
                    }
                )

                ThresholdSlider(
                    label = "Hoch",
                    valueText = "${unit.formatValue(alarms.highMgDl)} ${unit.label}",
                    value = alarms.highMgDl.toFloat(),
                    range = 140f..250f,
                    accent = GlucoseAmber,
                    onValueChange = { v ->
                        val newVal = v.roundToInt()
                        onUpdateAlarms {
                            it.copy(
                                highMgDl = newVal,
                                veryHighMgDl = maxOf(it.veryHighMgDl, newVal + 20)
                            )
                        }
                    }
                )

                ThresholdSlider(
                    label = "Sehr hoch (Dringend)",
                    valueText = "${unit.formatValue(alarms.veryHighMgDl)} ${unit.label}",
                    value = alarms.veryHighMgDl.toFloat(),
                    range = 180f..350f,
                    accent = GlucoseRed,
                    onValueChange = { v ->
                        val newVal = v.roundToInt()
                        onUpdateAlarms {
                            it.copy(
                                veryHighMgDl = newVal,
                                highMgDl = minOf(it.highMgDl, newVal - 20)
                            )
                        }
                    }
                )

                ThresholdSlider(
                    label = "Signalverlust-Alarm nach",
                    valueText = "${alarms.staleMinutes} Min",
                    value = alarms.staleMinutes.toFloat(),
                    range = 5f..45f,
                    accent = AccentCyan,
                    onValueChange = { v -> onUpdateAlarms { it.copy(staleMinutes = v.roundToInt()) } }
                )

                ThresholdSlider(
                    label = "Alarm-Wiederholung alle",
                    valueText = "${alarms.repeatMinutes} Min",
                    value = alarms.repeatMinutes.toFloat(),
                    range = 5f..60f,
                    accent = AccentCyan,
                    onValueChange = { v -> onUpdateAlarms { it.copy(repeatMinutes = v.roundToInt()) } }
                )
            }
        }

        // Watch Vibration Pulses & Optional Phone Sound/Vibration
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
                    text = "Watch-Vibration (Impulse) & Handy-Ton",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    text = "Sendet alle 2,5 Sek. einen frischen Alarm-Impuls an die Redmi Watch 5, damit die Uhr ca. 10 Sek. lang vibriert. Hinweis: HyperOS erlaubt Apps über Mi Fitness leider keinen getrennten Watch-Ton (nur Watch-Systemeinstellung).",
                    style = MaterialTheme.typography.bodySmall,
                    color = TextMuted
                )

                ThresholdSlider(
                    label = "Niedrig – Watch-Vibration",
                    valueText = "${alarms.lowVibrateSeconds} Sek (${com.libreglance.app.alarm.AlarmMediaPlayer.watchPulseCountFor(alarms.lowVibrateSeconds)}× Impuls)",
                    value = alarms.lowVibrateSeconds.toFloat(),
                    range = 2f..25f,
                    accent = GlucoseRed,
                    onValueChange = { v -> onUpdateAlarms { it.copy(lowVibrateSeconds = v.roundToInt()) } }
                )

                ThresholdSlider(
                    label = "Hoch – Watch-Vibration",
                    valueText = "${alarms.highVibrateSeconds} Sek (${com.libreglance.app.alarm.AlarmMediaPlayer.watchPulseCountFor(alarms.highVibrateSeconds)}× Impuls)",
                    value = alarms.highVibrateSeconds.toFloat(),
                    range = 2f..25f,
                    accent = GlucoseAmber,
                    onValueChange = { v -> onUpdateAlarms { it.copy(highVibrateSeconds = v.roundToInt()) } }
                )

                ToggleRow(
                    title = "Zusätzlich am Handy vibrieren & klingeln",
                    subtitle = "Standardmäßig AUS, damit nur die Redmi Watch 5 vibriert.",
                    checked = alarms.phoneAlarmEnabled,
                    onCheckedChange = { enabled -> onUpdateAlarms { it.copy(phoneAlarmEnabled = enabled) } }
                )

                if (alarms.phoneAlarmEnabled) {
                    ThresholdSlider(
                        label = "Niedrig – Handy-Alarmton",
                        valueText = if (alarms.lowSoundSeconds == 0) "Kein Ton" else "${alarms.lowSoundSeconds} Sek",
                        value = alarms.lowSoundSeconds.toFloat(),
                        range = 0f..30f,
                        accent = GlucoseRed,
                        onValueChange = { v -> onUpdateAlarms { it.copy(lowSoundSeconds = v.roundToInt()) } }
                    )

                    ThresholdSlider(
                        label = "Hoch – Handy-Alarmton",
                        valueText = if (alarms.highSoundSeconds == 0) "Kein Ton" else "${alarms.highSoundSeconds} Sek",
                        value = alarms.highSoundSeconds.toFloat(),
                        range = 0f..30f,
                        accent = GlucoseAmber,
                        onValueChange = { v -> onUpdateAlarms { it.copy(highSoundSeconds = v.roundToInt()) } }
                    )
                }
            }
        }

        // Optional periodic watch push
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
                    text = "Optional: Regelmäßiger Wert-Push an Redmi Watch 5",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    text = "Empfohlen ist \"Aus\" (nur Alarme senden). Bei Bedarf kann zusätzlich alle 15–60 Min der aktuelle Wert gesendet werden.",
                    style = MaterialTheme.typography.bodySmall,
                    color = TextMuted
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    listOf(0 to "Aus", 15 to "15m", 30 to "30m", 60 to "60m").forEach { (minVal, label) ->
                        FilterChip(
                            selected = alarms.periodicWatchPushMinutes == minVal,
                            onClick = { onUpdateAlarms { it.copy(periodicWatchPushMinutes = minVal) } },
                            label = { Text(label) }
                        )
                    }
                }
            }
        }

        Spacer(Modifier.height(12.dp))
    }
}

@Composable
private fun ToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
            Text(text = title, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
            Text(text = subtitle, style = MaterialTheme.typography.bodySmall, color = TextMuted)
        }
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

@Composable
private fun ThresholdSlider(
    label: String,
    valueText: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    accent: androidx.compose.ui.graphics.Color,
    onValueChange: (Float) -> Unit
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(text = label, style = MaterialTheme.typography.bodyMedium)
            Text(text = valueText, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Bold, color = accent)
        }
        Slider(
            value = value.coerceIn(range.start, range.endInclusive),
            onValueChange = onValueChange,
            valueRange = range
        )
    }
}
