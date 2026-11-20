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
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import com.libreglance.app.model.AppConfig
import com.libreglance.app.model.AppState
import com.libreglance.app.model.GlucoseUnit
import com.libreglance.app.ui.theme.AccentCyan
import com.libreglance.app.ui.theme.SurfaceCard
import com.libreglance.app.ui.theme.SurfaceElevated
import com.libreglance.app.ui.theme.TextMuted

@Composable
fun SetupScreen(
    state: AppState,
    onSaveAndConnect: (email: String, password: String, region: String, tld: String, autoTou: Boolean) -> Unit,
    onUpdateConfig: ((AppConfig) -> AppConfig) -> Unit,
    onResetSession: () -> Unit
) {
    val cfg = state.config
    var email by remember(cfg.email) { mutableStateOf(cfg.email) }
    var password by remember(cfg.password) { mutableStateOf(cfg.password) }
    var showPassword by remember { mutableStateOf(false) }
    var region by remember(cfg.region) { mutableStateOf(cfg.region) }
    var tld by remember(cfg.topLevelDomain) { mutableStateOf(cfg.topLevelDomain) }
    var autoTou by remember(cfg.autoAcceptTou) { mutableStateOf(cfg.autoAcceptTou) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // Step-by-step Libre 3 -> LibreLinkUp Guide
        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(20.dp),
            colors = CardDefaults.cardColors(containerColor = SurfaceElevated)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text(
                    text = "So verbindest du FreeStyle Libre 3",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = AccentCyan
                )
                Text(
                    text = "1. Öffne einmalig die FreeStyle Libre 3 App → Menü → Verbundene Apps → LibreLinkUp → Einladung an deine E-Mail senden.\n" +
                        "2. Einladung einmalig in der offiziellen LibreLinkUp-App annehmen (danach wird LibreLinkUp nicht mehr benötigt).\n" +
                        "3. Gib hier deine LibreLinkUp-Zugangsdaten ein. Passwort & Token werden verschlüsselt (Android Keystore AES-256) nur auf deinem Gerät gespeichert.",
                    style = MaterialTheme.typography.bodySmall,
                    color = TextMuted
                )
            }
        }

        // Credentials Card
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
                Text(
                    text = "LibreLinkUp Zugangsdaten",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold
                )

                OutlinedTextField(
                    value = email,
                    onValueChange = { email = it },
                    label = { Text("LibreLinkUp E-Mail") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
                    modifier = Modifier.fillMaxWidth()
                )

                OutlinedTextField(
                    value = password,
                    onValueChange = { password = it },
                    label = { Text("Passwort") },
                    singleLine = true,
                    visualTransformation = if (showPassword) VisualTransformation.None else PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                    trailingIcon = {
                        OutlinedButton(
                            onClick = { showPassword = !showPassword },
                            modifier = Modifier.padding(end = 4.dp)
                        ) {
                            Text(if (showPassword) "Verbergen" else "Zeigen")
                        }
                    },
                    modifier = Modifier.fillMaxWidth()
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedTextField(
                        value = region,
                        onValueChange = { region = it.lowercase() },
                        label = { Text("Region (leer = Auto)") },
                        placeholder = { Text("de / eu / eu2 / us") },
                        singleLine = true,
                        modifier = Modifier.weight(1.3f)
                    )
                    OutlinedTextField(
                        value = tld,
                        onValueChange = { tld = it.lowercase() },
                        label = { Text("Domain") },
                        placeholder = { Text("io") },
                        singleLine = true,
                        modifier = Modifier.weight(0.7f)
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                        Text("Nutzungsbedingungen auto-bestätigen", style = MaterialTheme.typography.bodyMedium)
                        Text(
                            "Löst LibreLinkUp Status-4 (TOU/PP) automatisch beim Login.",
                            style = MaterialTheme.typography.bodySmall,
                            color = TextMuted
                        )
                    }
                    Switch(checked = autoTou, onCheckedChange = { autoTou = it })
                }

                Button(
                    onClick = { onSaveAndConnect(email, password, region, tld, autoTou) },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Speichern & Live-Abruf starten")
                }

                OutlinedButton(
                    onClick = onResetSession,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Sitzung / Token zurücksetzen (Neu anmelden)")
                }
            }
        }

        // Patient picker if multiple LibreLinkUp connections exist
        if (state.patients.size > 1) {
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
                        text = "Sensor / Person auswählen",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                    state.patients.forEach { p ->
                        FilterChip(
                            selected = cfg.patientId == p.id,
                            onClick = {
                                onUpdateConfig {
                                    it.copy(patientId = p.id, patientName = p.displayName)
                                }
                            },
                            label = { Text(p.displayName) }
                        )
                    }
                }
            }
        }

        // Display & Polling Settings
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
                Text(
                    text = "Einheit & Abruf-Intervall",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold
                )

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    GlucoseUnit.entries.forEach { unitOption ->
                        FilterChip(
                            selected = cfg.unit == unitOption,
                            onClick = { onUpdateConfig { it.copy(unit = unitOption) } },
                            label = { Text(unitOption.label) }
                        )
                    }
                }

                Text(
                    text = "Abruf-Intervall (Libre 3 sendet jede Minute)",
                    style = MaterialTheme.typography.bodySmall,
                    color = TextMuted
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(1, 2, 3, 5).forEach { mins ->
                        FilterChip(
                            selected = cfg.pollIntervalMinutes == mins,
                            onClick = { onUpdateConfig { it.copy(pollIntervalMinutes = mins) } },
                            label = { Text("$mins Min") }
                        )
                    }
                }

                Text(
                    text = "Aktive LibreLinkUp API-Version: ${cfg.apiVersion} (aktualisiert sich automatisch bei HTTP 403)",
                    style = MaterialTheme.typography.bodySmall,
                    color = TextMuted
                )
            }
        }

        Spacer(Modifier.height(12.dp))
    }
}
