package com.libreglance.app.ui

import android.Manifest
import android.annotation.SuppressLint
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.lifecycle.lifecycleScope
import com.libreglance.app.LibreGlanceApp
import com.libreglance.app.alarm.NotificationHelper
import com.libreglance.app.data.GlucoseLogEntry
import com.libreglance.app.data.HealthConnectSync
import com.libreglance.app.model.AlarmType
import com.libreglance.app.model.CareEvent
import com.libreglance.app.model.GlucoseReading
import com.libreglance.app.model.PatientInfo
import com.libreglance.app.model.PersonProfile
import com.libreglance.app.model.TrendArrow
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import com.libreglance.app.service.GlucoseSyncService
import com.libreglance.app.service.SyncAlarmScheduler
import com.libreglance.app.ui.screens.AnalyzeScreen
import com.libreglance.app.ui.screens.DashboardScreen
import com.libreglance.app.ui.screens.SetupScreen
import com.libreglance.app.ui.screens.WatchAlarmScreen
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import com.libreglance.app.ui.theme.BgDark
import com.libreglance.app.ui.theme.LibreGlanceTheme
import com.libreglance.app.ui.theme.SurfaceCard
import com.libreglance.app.widget.CompactGlucoseWidget
import com.libreglance.app.widget.GraphGlucoseWidget
import com.libreglance.app.widget.LargeSeniorWidget
import com.libreglance.app.widget.WidgetUpdater

class MainActivity : ComponentActivity() {

    private val resumeTick = mutableIntStateOf(0)
    private var pendingCsvExportEntries: List<GlucoseLogEntry> = emptyList()
    private var pendingCsvExportEvents: List<CareEvent> = emptyList()
    private var pendingPdfExportEntries: List<GlucoseLogEntry> = emptyList()
    private var pendingPdfExportEvents: List<CareEvent> = emptyList()
    private var pendingPdfProfile: PersonProfile? = null
    private var pendingPdfPersonLabel: String = ""
    private var pendingPdfRangeLabel: String = ""
    private var pendingWearablePatient: PatientInfo? = null

    private val healthPermissionsLauncher =
        registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { result ->
            val target = pendingWearablePatient
            if (result.values.any { it } && target != null) {
                runWearableSync(target)
            } else {
                Toast.makeText(
                    this,
                    "Bitte in Health Connect Schritte, Training & Schlaf für LibreGlance freigeben.",
                    Toast.LENGTH_LONG
                ).show()
                HealthConnectSync.openHealthConnectSettings(this)
            }
        }

    private val createCsvLauncher =
        registerForActivityResult(ActivityResultContracts.CreateDocument("text/csv")) { uri ->
            if (uri == null) return@registerForActivityResult
            val entries = pendingCsvExportEntries
            val events = pendingCsvExportEvents
            val store = LibreGlanceApp.instance.store
            try {
                contentResolver.openOutputStream(uri)?.use { out ->
                    store.logManager.writeCsvToStream(entries, store.currentState().config.unit, out, events)
                }
                Toast.makeText(this, "CSV-Datei erfolgreich gespeichert ✓", Toast.LENGTH_SHORT).show()
            } catch (ex: Exception) {
                Toast.makeText(this, "CSV-Export fehlgeschlagen: ${ex.message}", Toast.LENGTH_LONG).show()
            }
        }

    private val createPdfLauncher =
        registerForActivityResult(ActivityResultContracts.CreateDocument("application/pdf")) { uri ->
            if (uri == null) return@registerForActivityResult
            val entries = pendingPdfExportEntries
            val events = pendingPdfExportEvents
            val prof = pendingPdfProfile
            val personLabel = pendingPdfPersonLabel
            val rangeLabel = pendingPdfRangeLabel
            val store = LibreGlanceApp.instance.store
            val state = store.currentState()
            val thresholds = prof?.toAnalysisThresholds(state.config.alarms) ?: state.config.alarms
            Toast.makeText(this, "PDF-Arztbericht wird erstellt…", Toast.LENGTH_SHORT).show()
            lifecycleScope.launch {
                val msg = withContext(Dispatchers.IO) {
                    try {
                        contentResolver.openOutputStream(uri)?.use { out ->
                            store.logManager.writePdfToStream(
                                entries = entries,
                                unit = state.config.unit,
                                thresholds = thresholds,
                                personLabel = personLabel,
                                rangeLabel = rangeLabel,
                                outputStream = out,
                                profile = prof,
                                events = events
                            )
                        }
                        "PDF-Arztbericht erfolgreich gespeichert ✓"
                    } catch (ex: Exception) {
                        "PDF-Export fehlgeschlagen: ${ex.message}"
                    }
                }
                Toast.makeText(this@MainActivity, msg, Toast.LENGTH_LONG).show()
            }
        }

    private val createBackupLauncher =
        registerForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
            if (uri == null) return@registerForActivityResult
            lifecycleScope.launch {
                val resultMsg = withContext(Dispatchers.IO) {
                    try {
                        val json = LibreGlanceApp.instance.store.exportBackupJson()
                        contentResolver.openOutputStream(uri)?.bufferedWriter(Charsets.UTF_8)?.use {
                            it.write(json)
                        }
                        "Backup erfolgreich gespeichert ✓"
                    } catch (ex: Exception) {
                        "Backup fehlgeschlagen: ${ex.message}"
                    }
                }
                Toast.makeText(this@MainActivity, resultMsg, Toast.LENGTH_LONG).show()
            }
        }

    private val importBackupLauncher =
        registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
            if (uri == null) return@registerForActivityResult
            lifecycleScope.launch {
                val summary = withContext(Dispatchers.IO) {
                    try {
                        val raw = contentResolver.openInputStream(uri)?.bufferedReader(Charsets.UTF_8)?.use {
                            it.readText()
                        }.orEmpty()
                        LibreGlanceApp.instance.store.restoreBackupOrCsv(raw)
                    } catch (_: Exception) {
                        null
                    }
                }
                if (summary != null && summary.success) {
                    WidgetUpdater.updateAllWidgets(this@MainActivity)
                    NotificationHelper.updateLiveNotification(this@MainActivity, LibreGlanceApp.instance.store.currentState())
                    Toast.makeText(
                        this@MainActivity,
                        "Importiert: ${summary.entriesRestored} Messwerte, ${summary.eventsRestored} Einträge, ${summary.profilesRestored} Profile ✓",
                        Toast.LENGTH_LONG
                    ).show()
                } else {
                    Toast.makeText(
                        this@MainActivity,
                        "Datei konnte nicht importiert werden (erwartet LibreGlance JSON-Backup oder CSV).",
                        Toast.LENGTH_LONG
                    ).show()
                }
            }
        }

    private val notificationPermissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            if (!granted) {
                Toast.makeText(
                    this,
                    "Ohne Benachrichtigungsrecht sind Statusleiste & Smartwatch-Alarme nicht sichtbar.",
                    Toast.LENGTH_LONG
                ).show()
            }
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        requestNotificationPermissionIfNeeded()
        handleWidgetPatientIntent(intent)

        val store = LibreGlanceApp.instance.store
        if (store.currentState().config.serviceEnabled) {
            GlucoseSyncService.start(this)
        }

        setContent {
            LibreGlanceTheme {
                LibreGlanceMainContent()
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleWidgetPatientIntent(intent)
    }

    private fun handleWidgetPatientIntent(intent: Intent?) {
        val patId = intent?.getStringExtra(EXTRA_PATIENT_ID)?.trim().orEmpty()
        if (patId.isNotEmpty()) {
            LibreGlanceApp.instance.store.selectActivePatient(patId)
            NotificationHelper.updateLiveNotification(this, LibreGlanceApp.instance.store.currentState())
        }
    }

    override fun onResume() {
        super.onResume()
        resumeTick.intValue++
    }

    @OptIn(ExperimentalMaterial3Api::class)
    @Composable
    private fun LibreGlanceMainContent() {
        val store = LibreGlanceApp.instance.store
        val state by store.state.collectAsState()
        var selectedTab by rememberSaveable { mutableIntStateOf(0) }

        Scaffold(
            containerColor = BgDark,
            topBar = {
                CenterAlignedTopAppBar(
                    title = { Text("LibreGlance", fontWeight = FontWeight.Bold) },
                    colors = TopAppBarDefaults.centerAlignedTopAppBarColors(
                        containerColor = BgDark
                    )
                )
            },
            bottomBar = {
                NavigationBar(containerColor = SurfaceCard) {
                    NavigationBarItem(
                        selected = selectedTab == 0,
                        onClick = { selectedTab = 0 },
                        icon = { Icon(Icons.Default.Home, contentDescription = "Übersicht") },
                        label = { Text("Übersicht") }
                    )
                    NavigationBarItem(
                        selected = selectedTab == 1,
                        onClick = { selectedTab = 1 },
                        icon = { Icon(Icons.Default.DateRange, contentDescription = "Analyse") },
                        label = { Text("Analyse") }
                    )
                    NavigationBarItem(
                        selected = selectedTab == 2,
                        onClick = { selectedTab = 2 },
                        icon = { Icon(Icons.Default.Notifications, contentDescription = "Alarme & Uhr") },
                        label = { Text("Alarme & Uhr") }
                    )
                    NavigationBarItem(
                        selected = selectedTab == 3,
                        onClick = { selectedTab = 3 },
                        icon = { Icon(Icons.Default.Settings, contentDescription = "Libre 3") },
                        label = { Text("Libre 3") }
                    )
                }
            }
        ) { innerPadding ->
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
            ) {
                when (selectedTab) {
                    0 -> {
                        val recentDashboardEvents = remember(
                            state.lastSyncMs,
                            state.eventRevision,
                            state.config.patientId
                        ) {
                            store.logManager.getCareEvents(
                                patientId = state.config.patientId.ifBlank { null },
                                sinceMs = System.currentTimeMillis() - 36L * 3_600_000L
                            )
                        }
                        DashboardScreen(
                            state = state,
                            recentEvents = recentDashboardEvents,
                            onAddCareEvent = { ev ->
                                store.upsertCareEvent(ev)
                                Toast.makeText(this@MainActivity, "${ev.template.emoji} ${ev.template.labelDe} gespeichert", Toast.LENGTH_SHORT).show()
                            },
                            onRefreshNow = {
                            if (state.config.demoMode) {
                                val nextVal = (state.latestReading?.mgDl ?: 116) + listOf(-4, -2, 0, 2, 5).random()
                                store.loadDemoData(nextVal.coerceIn(58, 220))
                                NotificationHelper.updateLiveNotification(this@MainActivity, store.currentState())
                                WidgetUpdater.updateAllWidgets(this@MainActivity)
                                Toast.makeText(this@MainActivity, "Demo-Wert aktualisiert", Toast.LENGTH_SHORT).show()
                            } else {
                                store.updateConfig { it.copy(serviceEnabled = true) }
                                GlucoseSyncService.triggerSyncNow(this@MainActivity)
                            }
                        },
                        onToggleService = { enabled ->
                            store.updateConfig { it.copy(serviceEnabled = enabled) }
                            if (enabled) {
                                requestNotificationPermissionIfNeeded()
                                GlucoseSyncService.start(this@MainActivity)
                            } else {
                                GlucoseSyncService.stop(this@MainActivity)
                            }
                        },
                        onToggleSnooze = {
                            if (state.isSnoozed()) {
                                store.setSnoozeMinutes(0)
                            } else {
                                store.setSnoozeMinutes(30)
                            }
                            NotificationHelper.updateLiveNotification(this@MainActivity, store.currentState())
                        },
                        onPushToWatch = {
                            requestNotificationPermissionIfNeeded()
                            val curState = store.currentState()
                            val nameForWatch = if (curState.patients.size > 1) {
                                curState.config.patientName.ifBlank { null }
                            } else null
                            NotificationHelper.postWatchValueSnapshot(
                                context = this@MainActivity,
                                state = curState,
                                personKey = curState.config.patientId.ifBlank { "default" },
                                personName = nameForWatch
                            )
                            Toast.makeText(
                                this@MainActivity,
                                "Wert-Benachrichtigung an Smartwatch gesendet",
                                Toast.LENGTH_SHORT
                            ).show()
                        },
                        onSelectPatient = { patId ->
                            store.selectActivePatient(patId)
                            NotificationHelper.updateLiveNotification(this@MainActivity, store.currentState())
                            WidgetUpdater.updateAllWidgets(this@MainActivity)
                        },
                        onSelectChartRangeHours = { hours ->
                            store.updateConfig { it.copy(chartRangeHours = hours) }
                        },
                        onSelectWidgetChartRangeHours = { hours ->
                            store.updateConfig { it.copy(widgetChartRangeHours = hours) }
                            WidgetUpdater.updateAllWidgets(this@MainActivity)
                        },
                        onPinCompactWidget = { patId -> requestPinWidget(CompactGlucoseWidget::class.java, patId) },
                        onPinGraphWidget = { patId ->
                            requestPinWidget(
                                GraphGlucoseWidget::class.java,
                                patId,
                                store.currentState().config.widgetChartRangeHours
                            )
                        },
                        onPinSeniorWidget = { patId -> requestPinWidget(LargeSeniorWidget::class.java, patId) },
                        onStartDemo = {
                            requestNotificationPermissionIfNeeded()
                            store.loadDemoData(114)
                            store.updateConfig { it.copy(serviceEnabled = true, demoMode = true) }
                            GlucoseSyncService.start(this@MainActivity)
                            WidgetUpdater.updateAllWidgets(this@MainActivity)
                            Toast.makeText(this@MainActivity, "Demo-Daten geladen & Widgets aktualisiert", Toast.LENGTH_SHORT).show()
                        },
                        onOpenSetup = { selectedTab = 3 }
                    )
                    }

                    1 -> AnalyzeScreen(
                        state = state,
                        logManager = store.logManager,
                        onSaveProfile = { prof ->
                            store.upsertProfile(prof)
                            Toast.makeText(this@MainActivity, "Profil '${prof.displayName}' gespeichert ✓", Toast.LENGTH_SHORT).show()
                        },
                        onDeleteCustomProfile = { profId ->
                            store.deleteCustomProfile(profId)
                            Toast.makeText(this@MainActivity, "Profil gelöscht", Toast.LENGTH_SHORT).show()
                        },
                        onAddCareEvent = { ev ->
                            store.upsertCareEvent(ev)
                            Toast.makeText(this@MainActivity, "${ev.template.emoji} ${ev.template.labelDe} gespeichert", Toast.LENGTH_SHORT).show()
                        },
                        onDeleteCareEvent = { evId ->
                            store.deleteCareEvent(evId)
                        },
                        onSyncWearableData = { patId, patName ->
                            val target = PatientInfo(patId.ifBlank { "default" }, patName.ifBlank { "Sensor" })
                            if (!HealthConnectSync.isSupported()) {
                                Toast.makeText(this@MainActivity, "Health Connect Direkt-Import benötigt Android 14+.", Toast.LENGTH_LONG).show()
                            } else if (HealthConnectSync.hasPermissions(this@MainActivity)) {
                                runWearableSync(target)
                            } else {
                                pendingWearablePatient = target
                                healthPermissionsLauncher.launch(HealthConnectSync.REQUIRED_PERMISSIONS)
                            }
                        },
                        onOpenHuaweiHealth = {
                            if (!HealthConnectSync.openHuaweiHealthApp(this@MainActivity)) {
                                HealthConnectSync.openHealthConnectSettings(this@MainActivity)
                            }
                        },
                        onExportCsvSave = { entries, events, personLabel ->
                            pendingCsvExportEntries = entries
                            pendingCsvExportEvents = events
                            val stamp = SimpleDateFormat("yyyy-MM-dd", Locale.GERMANY).format(Date())
                            val safeName = personLabel.replace(Regex("[^A-Za-z0-9_-]"), "_").ifBlank { "LibreGlance" }
                            createCsvLauncher.launch("LibreGlance_${safeName}_$stamp.csv")
                        },
                        onExportPdfSave = { entries, events, prof, personLabel, rangeLabel ->
                            pendingPdfExportEntries = entries
                            pendingPdfExportEvents = events
                            pendingPdfProfile = prof
                            pendingPdfPersonLabel = personLabel
                            pendingPdfRangeLabel = rangeLabel
                            val stamp = SimpleDateFormat("yyyy-MM-dd", Locale.GERMANY).format(Date())
                            val safeName = personLabel.replace(Regex("[^A-Za-z0-9_-]"), "_").ifBlank { "LibreGlance" }
                            createPdfLauncher.launch("LibreGlance_${safeName}_$stamp.pdf")
                        },
                        onShareCsv = { entries, events, personLabel ->
                            shareExportedFile(
                                mimeType = "text/csv",
                                fileName = "LibreGlance_${personLabel.replace(Regex("[^A-Za-z0-9_-]"), "_")}.csv",
                                entries = entries,
                                events = events,
                                profile = null,
                                personLabel = personLabel,
                                rangeLabel = ""
                            )
                        },
                        onSharePdf = { entries, events, prof, personLabel, rangeLabel ->
                            shareExportedFile(
                                mimeType = "application/pdf",
                                fileName = "LibreGlance_${personLabel.replace(Regex("[^A-Za-z0-9_-]"), "_")}.pdf",
                                entries = entries,
                                events = events,
                                profile = prof,
                                personLabel = personLabel,
                                rangeLabel = rangeLabel
                            )
                        }
                    )

                    2 -> {
                        val refreshKey = resumeTick.intValue // re-evaluate permission badges on resume
                        val batteryOk = refreshKey >= 0 && isBatteryOptimizationIgnored()
                        val exactOk = refreshKey >= 0 && SyncAlarmScheduler.canUseExactAlarms(this@MainActivity)
                        WatchAlarmScreen(
                            state = state,
                            isBatteryOptimizationIgnored = batteryOk,
                            canScheduleExactAlarms = exactOk,
                        onUpdateAlarms = { transform ->
                            store.updateConfig { cfg -> cfg.copy(alarms = transform(cfg.alarms)) }
                            WidgetUpdater.updateAllWidgets(this@MainActivity)
                        },
                        onSendTestLowAlarm = {
                            requestNotificationPermissionIfNeeded()
                            val testLow = GlucoseReading(
                                mgDl = 64,
                                timestampMs = System.currentTimeMillis(),
                                trend = TrendArrow.FALLING,
                                deltaMgDl = -5
                            )
                            NotificationHelper.postGlucoseAlarm(
                                context = this@MainActivity,
                                alarmType = AlarmType.LOW,
                                reading = testLow,
                                state = store.currentState(),
                                isTest = true
                            )
                            Toast.makeText(
                                this@MainActivity,
                                "Test NIEDRIG (${state.config.alarms.lowVibrateSeconds}s Vib / ${state.config.alarms.lowSoundSeconds}s Ton)",
                                Toast.LENGTH_SHORT
                            ).show()
                        },
                        onSendTestHighAlarm = {
                            requestNotificationPermissionIfNeeded()
                            val testHigh = GlucoseReading(
                                mgDl = 215,
                                timestampMs = System.currentTimeMillis(),
                                trend = TrendArrow.RISING,
                                deltaMgDl = +6
                            )
                            NotificationHelper.postGlucoseAlarm(
                                context = this@MainActivity,
                                alarmType = AlarmType.HIGH,
                                reading = testHigh,
                                state = store.currentState(),
                                isTest = true
                            )
                            Toast.makeText(
                                this@MainActivity,
                                "Test HOCH (${state.config.alarms.highVibrateSeconds}s Vib / ${state.config.alarms.highSoundSeconds}s Ton)",
                                Toast.LENGTH_SHORT
                            ).show()
                        },
                        onPushCurrentToWatch = {
                            requestNotificationPermissionIfNeeded()
                            val curState = store.currentState()
                            val nameForWatch = if (curState.patients.size > 1) {
                                curState.config.patientName.ifBlank { null }
                            } else null
                            NotificationHelper.postWatchValueSnapshot(
                                context = this@MainActivity,
                                state = curState,
                                personKey = curState.config.patientId.ifBlank { "default" },
                                personName = nameForWatch
                            )
                            Toast.makeText(this@MainActivity, "Aktueller Wert an Smartwatch gesendet", Toast.LENGTH_SHORT).show()
                        },
                        onOpenWatchApp = { openSmartwatchApp() },
                        onOpenNotificationSettings = { openAppNotificationSettings() },
                            onRequestBatteryOptimization = { requestIgnoreBatteryOptimizations() },
                            onRequestExactAlarmPermission = { requestExactAlarmPermission() }
                        )
                    }

                    3 -> SetupScreen(
                        state = state,
                        onSaveAccount = { account ->
                            requestNotificationPermissionIfNeeded()
                            store.upsertAccount(account)
                            GlucoseSyncService.triggerSyncNow(this@MainActivity)
                            Toast.makeText(
                                this@MainActivity,
                                "Konto gespeichert – verbinde mit LibreLinkUp…",
                                Toast.LENGTH_SHORT
                            ).show()
                        },
                        onRemoveAccount = { accountId ->
                            store.removeAccount(accountId)
                            WidgetUpdater.updateAllWidgets(this@MainActivity)
                            NotificationHelper.updateLiveNotification(this@MainActivity, store.currentState())
                            Toast.makeText(this@MainActivity, "Konto entfernt", Toast.LENGTH_SHORT).show()
                        },
                        onUpdateConfig = { transform ->
                            store.updateConfig(transform)
                            WidgetUpdater.updateAllWidgets(this@MainActivity)
                            NotificationHelper.updateLiveNotification(this@MainActivity, store.currentState())
                        },
                        onSelectPatient = { patId ->
                            store.selectActivePatient(patId)
                            WidgetUpdater.updateAllWidgets(this@MainActivity)
                            NotificationHelper.updateLiveNotification(this@MainActivity, store.currentState())
                            if (!store.currentState().config.demoMode && store.currentState().config.serviceEnabled) {
                                GlucoseSyncService.triggerSyncNow(this@MainActivity)
                            }
                        },
                        onResetSession = { accountId ->
                            store.clearSession(accountId)
                            Toast.makeText(this@MainActivity, "Sitzung zurückgesetzt", Toast.LENGTH_SHORT).show()
                        },
                        onExportBackup = {
                            val stamp = SimpleDateFormat("yyyy-MM-dd", Locale.GERMANY).format(Date())
                            createBackupLauncher.launch("LibreGlance_Backup_$stamp.json")
                        },
                        onImportBackupOrCsv = {
                            importBackupLauncher.launch(arrayOf("application/json", "text/csv", "text/comma-separated-values", "text/plain", "*/*"))
                        }
                    )
                }
            }
        }
    }

    private fun runWearableSync(target: PatientInfo) {
        lifecycleScope.launch {
            val res = withContext(Dispatchers.IO) {
                HealthConnectSync.syncRecentWearableData(this@MainActivity, target, daysBack = 14)
            }
            Toast.makeText(this@MainActivity, res.message, Toast.LENGTH_LONG).show()
        }
    }

    private fun shareExportedFile(
        mimeType: String,
        fileName: String,
        entries: List<GlucoseLogEntry>,
        events: List<CareEvent>,
        profile: PersonProfile?,
        personLabel: String,
        rangeLabel: String
    ) {
        val store = LibreGlanceApp.instance.store
        val cur = store.currentState()
        val thresholds = profile?.toAnalysisThresholds(cur.config.alarms) ?: cur.config.alarms
        if (mimeType == "application/pdf") {
            Toast.makeText(this, "PDF-Arztbericht wird erstellt…", Toast.LENGTH_SHORT).show()
        }
        lifecycleScope.launch {
            val result = withContext(Dispatchers.IO) {
                try {
                    val file = if (mimeType == "application/pdf") {
                        store.logManager.createExportPdfFile(
                            entries = entries,
                            unit = cur.config.unit,
                            thresholds = thresholds,
                            personLabel = personLabel,
                            rangeLabel = rangeLabel,
                            fileName = fileName,
                            profile = profile,
                            events = events
                        )
                    } else {
                        store.logManager.createExportCsvFile(
                            entries = entries,
                            unit = cur.config.unit,
                            fileName = fileName,
                            events = events
                        )
                    }
                    Result.success(file)
                } catch (ex: Exception) {
                    Result.failure(ex)
                }
            }
            result.onSuccess { file ->
                try {
                    val uri = FileProvider.getUriForFile(this@MainActivity, "${packageName}.fileprovider", file)
                    val intent = Intent(Intent.ACTION_SEND).apply {
                        type = mimeType
                        putExtra(Intent.EXTRA_STREAM, uri)
                        putExtra(Intent.EXTRA_SUBJECT, "LibreGlance Medizinischer Glukose-Bericht ($personLabel)")
                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    }
                    startActivity(Intent.createChooser(intent, "LibreGlance Bericht teilen"))
                } catch (ex: Exception) {
                    Toast.makeText(this@MainActivity, "Teilen fehlgeschlagen: ${ex.message}", Toast.LENGTH_LONG).show()
                }
            }.onFailure { ex ->
                Toast.makeText(this@MainActivity, "Teilen fehlgeschlagen: ${ex.message}", Toast.LENGTH_LONG).show()
            }
        }
    }

    private fun requestNotificationPermissionIfNeeded() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) {
                notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
    }

    private fun requestPinWidget(widgetClass: Class<*>, patientId: String? = null, rangeHours: Int? = null) {
        val manager = AppWidgetManager.getInstance(this)
        val provider = ComponentName(this, widgetClass)
        if (manager.isRequestPinAppWidgetSupported) {
            val store = LibreGlanceApp.instance.store
            store.setPendingPinPatientId(patientId)
            store.setPendingPinChartRangeHours(rangeHours)
            manager.requestPinAppWidget(provider, null, null)
        } else {
            Toast.makeText(
                this,
                "Bitte Widget über langen Druck auf den Startbildschirm → Widgets → LibreGlance hinzufügen.",
                Toast.LENGTH_LONG
            ).show()
        }
    }

    private fun openSmartwatchApp() {
        val packages = listOf(
            "com.mi.health",
            "com.xiaomi.wearable",
            "com.samsung.android.app.watchmanager",
            "com.huami.watch.hmwatchmanager",
            "com.garmin.android.apps.connectmobile",
            "com.huawei.health",
            "com.google.android.wearable.app",
            "com.fitbit.FitbitMobile"
        )
        for (pkg in packages) {
            val intent = packageManager.getLaunchIntentForPackage(pkg)
            if (intent != null) {
                startActivity(intent)
                return
            }
        }
        Toast.makeText(
            this,
            "Keine Smartwatch-App gefunden – öffne App-Benachrichtigungen.",
            Toast.LENGTH_SHORT
        ).show()
        openAppNotificationSettings()
    }

    private fun openAppNotificationSettings() {
        val intent = Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).apply {
            putExtra(Settings.EXTRA_APP_PACKAGE, packageName)
        }
        startActivity(intent)
    }

    private fun isBatteryOptimizationIgnored(): Boolean {
        val pm = getSystemService(POWER_SERVICE) as PowerManager
        return pm.isIgnoringBatteryOptimizations(packageName)
    }

    @SuppressLint("BatteryLife")
    private fun requestIgnoreBatteryOptimizations() {
        if (isBatteryOptimizationIgnored()) {
            Toast.makeText(this, "Akku-Optimierung ist bereits deaktiviert ✓", Toast.LENGTH_SHORT).show()
            return
        }
        try {
            val intent = Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS).apply {
                data = Uri.parse("package:$packageName")
            }
            startActivity(intent)
        } catch (_: Exception) {
            startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
        }
    }

    private fun requestExactAlarmPermission() {
        if (SyncAlarmScheduler.canUseExactAlarms(this)) {
            Toast.makeText(this, "Exakte Doze-Alarme sind bereits aktiv ✓", Toast.LENGTH_SHORT).show()
            return
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            try {
                val intent = Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM).apply {
                    data = Uri.parse("package:$packageName")
                }
                startActivity(intent)
            } catch (_: Exception) {
                Toast.makeText(
                    this,
                    "Bitte unter Apps → LibreGlance → Wecker und Erinnerungen aktivieren.",
                    Toast.LENGTH_LONG
                ).show()
            }
        }
    }

    companion object {
        const val EXTRA_PATIENT_ID = "extra_patient_id"
    }
}
