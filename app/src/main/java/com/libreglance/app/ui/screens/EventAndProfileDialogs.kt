package com.libreglance.app.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import com.libreglance.app.model.CareEvent
import com.libreglance.app.model.CareEventCategory
import com.libreglance.app.model.CareEventTemplate
import com.libreglance.app.model.GlucoseUnit
import com.libreglance.app.model.PersonProfile
import com.libreglance.app.model.ProfilePreset
import com.libreglance.app.ui.theme.AccentCyan
import com.libreglance.app.ui.theme.GlucoseAmber
import com.libreglance.app.ui.theme.GlucoseGreen
import com.libreglance.app.ui.theme.GlucoseRed
import com.libreglance.app.ui.theme.SurfaceCard
import com.libreglance.app.ui.theme.TextMuted
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun QuickAddEventDialog(
    patientId: String,
    patientName: String,
    referenceNowMs: Long = System.currentTimeMillis(),
    onDismiss: () -> Unit,
    onSaveEvent: (CareEvent) -> Unit
) {
    var selectedCategory by remember { mutableStateOf(CareEventCategory.MEAL) }
    var selectedTemplate by remember { mutableStateOf(CareEventTemplate.BREAKFAST) }
    var offsetMinutes by remember { mutableIntStateOf(0) }
    var amountText by remember { mutableStateOf("") }
    var noteText by remember { mutableStateOf("") }

    val timeFmt = remember { SimpleDateFormat("dd.MM. HH:mm", Locale.GERMANY) }
    val eventStartMs = referenceNowMs - offsetMinutes * 60_000L

    Dialog(onDismissRequest = onDismiss) {
        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(22.dp),
            colors = CardDefaults.cardColors(containerColor = SurfaceCard)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = "Eintrag hinzufügen (${patientName.ifBlank { "Sensor" }})",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = AccentCyan
                )

                // Category Chips
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    CareEventCategory.entries.forEach { cat ->
                        FilterChip(
                            selected = selectedCategory == cat,
                            onClick = {
                                selectedCategory = cat
                                selectedTemplate = CareEventTemplate.entries.first { it.category == cat }
                            },
                            label = { Text(cat.labelDe) }
                        )
                    }
                }

                // Template Presets for Selected Category
                Text(
                    text = "Vorlage wählen:",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    CareEventTemplate.entries
                        .filter { it.category == selectedCategory && it != CareEventTemplate.DAILY_STEPS }
                        .forEach { tpl ->
                            FilterChip(
                                selected = selectedTemplate == tpl,
                                onClick = { selectedTemplate = tpl },
                                label = { Text("${tpl.emoji} ${tpl.labelDe}") }
                            )
                        }
                }

                // Time Offset Selector
                Text(
                    text = "Zeitpunkt: ${timeFmt.format(Date(eventStartMs))}",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Medium
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    listOf(
                        0 to "Jetzt",
                        15 to "-15m",
                        30 to "-30m",
                        60 to "-1h",
                        120 to "-2h",
                        240 to "-4h"
                    ).forEach { (mins, label) ->
                        FilterChip(
                            selected = offsetMinutes == mins,
                            onClick = { offsetMinutes = mins },
                            label = { Text(label) }
                        )
                    }
                }

                OutlinedTextField(
                    value = amountText,
                    onValueChange = { raw -> amountText = raw.filter { it.isDigit() }.take(4) },
                    label = { Text(selectedTemplate.unitHintDe) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.fillMaxWidth()
                )

                OutlinedTextField(
                    value = noteText,
                    onValueChange = { noteText = it.take(120) },
                    label = {
                        Text(
                            when (selectedCategory) {
                                CareEventCategory.MEAL -> "Notiz (z. B. Brot, Obst, Pasta)"
                                CareEventCategory.DRINK -> "Notiz (z. B. mit Milch, ungesüßt)"
                                CareEventCategory.INSULIN -> "Notiz (z. B. NovoRapid, Tresiba, Korrektur)"
                                CareEventCategory.ACTIVITY -> "Notiz (z. B. moderat, intensiv)"
                                CareEventCategory.SLEEP -> "Notiz (z. B. gut geschlafen)"
                            }
                        )
                    },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                Spacer(Modifier.height(4.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(
                        onClick = onDismiss,
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("Abbrechen")
                    }
                    Button(
                        onClick = {
                            val amount = amountText.toIntOrNull() ?: 0
                            val endMs = if (
                                (selectedCategory == CareEventCategory.ACTIVITY || selectedCategory == CareEventCategory.SLEEP) &&
                                amount > 0
                            ) {
                                eventStartMs + amount * 60_000L
                            } else {
                                eventStartMs
                            }
                            val startAdjusted = if (selectedCategory == CareEventCategory.SLEEP && amount > 0 && offsetMinutes == 0) {
                                referenceNowMs - amount * 60_000L
                            } else {
                                eventStartMs
                            }
                            val endAdjusted = if (selectedCategory == CareEventCategory.SLEEP && amount > 0 && offsetMinutes == 0) {
                                referenceNowMs
                            } else {
                                endMs
                            }
                            val ev = CareEvent(
                                id = "ev_${System.currentTimeMillis()}",
                                timestampMs = startAdjusted,
                                endTimestampMs = endAdjusted,
                                patientId = patientId.ifBlank { "default" },
                                patientName = patientName.ifBlank { "Sensor" },
                                template = selectedTemplate,
                                amountValue = amount,
                                note = noteText.trim(),
                                source = "Manuell"
                            )
                            onSaveEvent(ev)
                        },
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("Speichern")
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ProfileEditorDialog(
    initialProfile: PersonProfile?,
    unit: GlucoseUnit,
    onDismiss: () -> Unit,
    onSaveProfile: (PersonProfile) -> Unit,
    onDeleteCustomProfile: ((String) -> Unit)? = null
) {
    val isCreatingNew = initialProfile == null
    var name by remember { mutableStateOf(initialProfile?.displayName.orEmpty()) }
    var notes by remember { mutableStateOf(initialProfile?.therapyNotes.orEmpty()) }
    var preset by remember { mutableStateOf(initialProfile?.preset ?: ProfilePreset.STANDARD) }
    var veryLow by remember { mutableFloatStateOf((initialProfile?.veryLowMgDl ?: 55).toFloat()) }
    var low by remember { mutableFloatStateOf((initialProfile?.lowMgDl ?: 70).toFloat()) }
    var high by remember { mutableFloatStateOf((initialProfile?.highMgDl ?: 180).toFloat()) }
    var veryHigh by remember { mutableFloatStateOf((initialProfile?.veryHighMgDl ?: 250).toFloat()) }
    var targetTir by remember { mutableFloatStateOf((initialProfile?.targetTirPercent ?: 70).toFloat()) }
    var targetGmi by remember { mutableFloatStateOf((initialProfile?.targetGmiPercent ?: 7.0).toFloat()) }

    fun applyPreset(p: ProfilePreset) {
        preset = p
        if (p != ProfilePreset.CUSTOM) {
            veryLow = p.veryLowMgDl.toFloat()
            low = p.lowMgDl.toFloat()
            high = p.highMgDl.toFloat()
            veryHigh = p.veryHighMgDl.toFloat()
            targetTir = p.targetTirPercent.toFloat()
            targetGmi = p.targetGmiPercent.toFloat()
        }
    }

    Dialog(onDismissRequest = onDismiss) {
        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(22.dp),
            colors = CardDefaults.cardColors(containerColor = SurfaceCard)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = if (isCreatingNew) {
                        "Neues Personen-Profil erstellen"
                    } else {
                        "Analyse-Kriterien: ${initialProfile?.displayName}"
                    },
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = AccentCyan
                )

                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it.take(40) },
                    label = { Text("Name der Person / des Profils") },
                    placeholder = { Text("z. B. Mama, Papa, Oma, Sport-Profil") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                OutlinedTextField(
                    value = notes,
                    onValueChange = { notes = it.take(100) },
                    label = { Text("Therapie-Notiz (optional, für PDF-Bericht)") },
                    placeholder = { Text("z. B. Typ 2, Metformin / Senioren-Ziel") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                Text(
                    text = "Kriterien-Vorlage wählen:",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    ProfilePreset.entries.forEach { p ->
                        FilterChip(
                            selected = preset == p,
                            onClick = { applyPreset(p) },
                            label = { Text(p.labelDe) }
                        )
                    }
                }

                ProfileSliderRow(
                    label = "Sehr niedrig",
                    valueText = "${unit.formatValue(veryLow.roundToInt())} ${unit.label}",
                    value = veryLow,
                    range = 45f..75f,
                    accent = GlucoseRed,
                    onChange = { v ->
                        preset = ProfilePreset.CUSTOM
                        veryLow = v
                        if (low < v + 5f) low = v + 5f
                    }
                )

                ProfileSliderRow(
                    label = "Zielbereich Untergrenze",
                    valueText = "${unit.formatValue(low.roundToInt())} ${unit.label}",
                    value = low,
                    range = 55f..110f,
                    accent = GlucoseGreen,
                    onChange = { v ->
                        preset = ProfilePreset.CUSTOM
                        low = v
                        if (veryLow > v - 5f) veryLow = (v - 5f).coerceAtLeast(45f)
                        if (high < v + 25f) high = v + 25f
                    }
                )

                ProfileSliderRow(
                    label = "Zielbereich Obergrenze",
                    valueText = "${unit.formatValue(high.roundToInt())} ${unit.label}",
                    value = high,
                    range = 120f..230f,
                    accent = GlucoseGreen,
                    onChange = { v ->
                        preset = ProfilePreset.CUSTOM
                        high = v
                        if (veryHigh < v + 20f) veryHigh = v + 20f
                    }
                )

                ProfileSliderRow(
                    label = "Sehr hoch",
                    valueText = "${unit.formatValue(veryHigh.roundToInt())} ${unit.label}",
                    value = veryHigh,
                    range = 160f..320f,
                    accent = GlucoseAmber,
                    onChange = { v ->
                        preset = ProfilePreset.CUSTOM
                        veryHigh = v
                        if (high > v - 20f) high = (v - 20f).coerceAtLeast(120f)
                    }
                )

                ProfileSliderRow(
                    label = "Ziel-Quote im Zielbereich (TIR)",
                    valueText = "≥ ${targetTir.roundToInt()}%",
                    value = targetTir,
                    range = 40f..95f,
                    accent = AccentCyan,
                    onChange = { v ->
                        preset = ProfilePreset.CUSTOM
                        targetTir = v
                    }
                )

                if (!isCreatingNew && initialProfile?.isCustomCreated == true && onDeleteCustomProfile != null) {
                    OutlinedButton(
                        onClick = { onDeleteCustomProfile(initialProfile.id) },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("Eigenes Profil löschen", color = GlucoseRed)
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(
                        onClick = onDismiss,
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("Abbrechen")
                    }
                    Button(
                        onClick = {
                            val id = initialProfile?.id ?: "prof_${System.currentTimeMillis()}"
                            val cleanName = name.trim().ifEmpty { "Profil" }
                            onSaveProfile(
                                PersonProfile(
                                    id = id,
                                    displayName = cleanName,
                                    preset = preset,
                                    veryLowMgDl = veryLow.roundToInt(),
                                    lowMgDl = low.roundToInt(),
                                    highMgDl = high.roundToInt(),
                                    veryHighMgDl = veryHigh.roundToInt(),
                                    targetTirPercent = targetTir.roundToInt(),
                                    targetGmiPercent = (targetGmi * 10).roundToInt() / 10.0,
                                    therapyNotes = notes.trim(),
                                    isCustomCreated = initialProfile?.isCustomCreated ?: true
                                )
                            )
                        },
                        enabled = name.isNotBlank() || !isCreatingNew,
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("Speichern")
                    }
                }
            }
        }
    }
}

@Composable
private fun ProfileSliderRow(
    label: String,
    valueText: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    accent: androidx.compose.ui.graphics.Color,
    onChange: (Float) -> Unit
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(text = label, style = MaterialTheme.typography.bodySmall)
            Text(text = valueText, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Bold, color = accent)
        }
        Slider(
            value = value.coerceIn(range.start, range.endInclusive),
            onValueChange = onChange,
            valueRange = range
        )
    }
}
