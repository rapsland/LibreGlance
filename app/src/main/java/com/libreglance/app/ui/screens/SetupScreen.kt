package com.libreglance.app.ui.screens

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
import com.libreglance.app.BuildConfig
import com.libreglance.app.model.AppConfig
import com.libreglance.app.model.AppState
import com.libreglance.app.model.GlucoseUnit
import com.libreglance.app.model.LibreAccount
import com.libreglance.app.ui.theme.AccentCyan
import com.libreglance.app.ui.theme.GlucoseRed
import com.libreglance.app.ui.theme.SurfaceCard
import com.libreglance.app.ui.theme.SurfaceElevated
import com.libreglance.app.ui.theme.TextMuted

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SetupScreen(
    state: AppState,
    onSaveAccount: (LibreAccount) -> Unit,
    onRemoveAccount: (String) -> Unit,
    onUpdateConfig: ((AppConfig) -> AppConfig) -> Unit,
    onSelectPatient: (String) -> Unit,
    onResetSession: (String?) -> Unit,
    onExportBackup: () -> Unit = {},
    onImportBackupOrCsv: () -> Unit = {}
) {
    val cfg = state.config
    val accounts = cfg.effectiveAccounts()

    // null = adding new account when showEditor=true; non-null = editing that account ID
    var editingAccountId by remember { mutableStateOf<String?>(null) }
    var showEditor by remember(accounts.isEmpty()) { mutableStateOf(accounts.isEmpty()) }

    var label by remember { mutableStateOf("") }
    var email by remember { mutableStateOf(cfg.email) }
    var password by remember { mutableStateOf(cfg.password) }
    var showPassword by remember { mutableStateOf(false) }
    var region by remember { mutableStateOf(cfg.region) }
    var tld by remember { mutableStateOf(cfg.topLevelDomain) }
    var autoTou by remember { mutableStateOf(cfg.autoAcceptTou) }

    fun openEditorFor(account: LibreAccount?) {
        editingAccountId = account?.id
        label = account?.label.orEmpty()
        email = account?.email.orEmpty()
        password = account?.password.orEmpty()
        region = account?.region.orEmpty()
        tld = account?.topLevelDomain ?: "io"
        autoTou = account?.autoAcceptTou ?: true
        showPassword = false
        showEditor = true
    }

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
                        "3. Du kannst 1 Konto mit mehreren Personen ODER mehrere getrennte LibreLinkUp-Konten gleichzeitig verbinden. Alle Zugangsdaten werden verschlüsselt (Android Keystore AES-256) nur lokal gespeichert.",
                    style = MaterialTheme.typography.bodySmall,
                    color = TextMuted
                )
            }
        }

        // Connected Accounts Card (Multi-Account Management)
        if (accounts.isNotEmpty()) {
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
                        text = "Verbundene LibreLinkUp-Konten (${accounts.size})",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold
                    )

                    accounts.forEachIndexed { idx, acc ->
                        val accPatients = state.patients.filter { it.accountId == acc.id }
                        val patientNames = accPatients.joinToString(", ") { it.displayName }
                        Card(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(14.dp),
                            colors = CardDefaults.cardColors(containerColor = SurfaceElevated)
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Text(
                                    text = if (acc.label.isNotBlank()) {
                                        "${acc.label} (${acc.email})"
                                    } else {
                                        "Konto ${idx + 1}: ${acc.email}"
                                    },
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.SemiBold
                                )
                                val meta = buildList {
                                    if (acc.region.isNotBlank()) add("Region: ${acc.region.uppercase()}")
                                    if (patientNames.isNotBlank()) add("Sensoren: $patientNames")
                                }.joinToString(" · ")
                                if (meta.isNotBlank()) {
                                    Text(
                                        text = meta,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = AccentCyan
                                    )
                                }
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    OutlinedButton(
                                        onClick = { openEditorFor(acc) },
                                        modifier = Modifier.weight(1f)
                                    ) {
                                        Text("Bearbeiten")
                                    }
                                    OutlinedButton(
                                        onClick = { onResetSession(acc.id) },
                                        modifier = Modifier.weight(1f)
                                    ) {
                                        Text("Neu-Login")
                                    }
                                    OutlinedButton(
                                        onClick = {
                                            if (editingAccountId == acc.id) {
                                                showEditor = false
                                                editingAccountId = null
                                            }
                                            onRemoveAccount(acc.id)
                                        }
                                    ) {
                                        Text("✕", color = GlucoseRed)
                                    }
                                }
                            }
                        }
                    }

                    Button(
                        onClick = { openEditorFor(null) },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("+ Weiteres LibreLinkUp-Konto hinzufügen")
                    }
                }
            }
        }

        // Credentials Form Card (visible on first setup or when adding/editing an account)
        if (showEditor) {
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
                        text = when {
                            accounts.isEmpty() -> "LibreLinkUp Zugangsdaten"
                            editingAccountId != null -> "LibreLinkUp-Konto bearbeiten"
                            else -> "Weiteres LibreLinkUp-Konto hinzufügen"
                        },
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold
                    )

                    OutlinedTextField(
                        value = label,
                        onValueChange = { label = it },
                        label = { Text("Bezeichnung (optional, z. B. Mama / Papa)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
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

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        if (accounts.isNotEmpty()) {
                            OutlinedButton(
                                onClick = {
                                    showEditor = false
                                    editingAccountId = null
                                },
                                modifier = Modifier.weight(0.8f)
                            ) {
                                Text("Abbrechen")
                            }
                        }
                        Button(
                            onClick = {
                                val targetId = editingAccountId ?: if (accounts.isEmpty()) {
                                    AppConfig.PRIMARY_ACCOUNT_ID
                                } else {
                                    "acc_${System.currentTimeMillis()}"
                                }
                                onSaveAccount(
                                    LibreAccount(
                                        id = targetId,
                                        label = label.trim(),
                                        email = email.trim(),
                                        password = password,
                                        region = region.trim(),
                                        topLevelDomain = tld.trim().ifEmpty { "io" },
                                        autoAcceptTou = autoTou
                                    )
                                )
                                showEditor = false
                                editingAccountId = null
                            },
                            enabled = email.isNotBlank() && password.isNotBlank(),
                            modifier = Modifier.weight(1.2f)
                        ) {
                            Text("Speichern & Live-Abruf")
                        }
                    }

                    if (accounts.isEmpty()) {
                        OutlinedButton(
                            onClick = { onResetSession(null) },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text("Sitzung / Token zurücksetzen (Neu anmelden)")
                        }
                    }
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
                    Text(
                        text = "Bestimmt den aktiven Sensor für Übersicht, Statusleiste & Alarme. Einzelne Widgets können unabhängig davon jeweils einer eigenen Person zugewiesen werden.",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextMuted
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        state.patients.forEach { p ->
                            FilterChip(
                                selected = cfg.patientId == p.id,
                                onClick = { onSelectPatient(p.id) },
                                label = { Text(p.displayName) }
                            )
                        }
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

        // Synced Watch Auto-Send & High/Low Alarm Options
        WatchAutoAndAlarmCard(
            alarms = cfg.alarms,
            unit = cfg.unit,
            serviceEnabled = cfg.serviceEnabled,
            patientCount = state.patients.size,
            onUpdateAlarms = { transform ->
                onUpdateConfig { c -> c.copy(alarms = transform(c.alarms)) }
            }
        )

        // Portable Backup & Restore Card (JSON / CSV)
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
                    text = "Datensicherung & Umzug (JSON / CSV)",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = AccentCyan
                )
                Text(
                    text = "Sichert Profile, Alarme, Tagebuch & Messwert-Historie aus der SQLite-Datenbank (ohne LibreLinkUp-Passwörter).",
                    style = MaterialTheme.typography.bodySmall,
                    color = TextMuted
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Button(
                        onClick = onExportBackup,
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("Backup sichern")
                    }
                    OutlinedButton(
                        onClick = onImportBackupOrCsv,
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("Importieren")
                    }
                }
            }
        }

        // App Version & Info Card
        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(20.dp),
            colors = CardDefaults.cardColors(containerColor = SurfaceCard)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Text(
                    text = "App-Informationen",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    text = "LibreGlance Version: v${BuildConfig.VERSION_NAME} (Build ${BuildConfig.VERSION_CODE})",
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Medium,
                    color = AccentCyan
                )
                Text(
                    text = "LibreLinkUp API-Protokoll: v${cfg.apiVersion}",
                    style = MaterialTheme.typography.bodySmall,
                    color = TextMuted
                )
            }
        }

        Spacer(Modifier.height(12.dp))
    }
}
