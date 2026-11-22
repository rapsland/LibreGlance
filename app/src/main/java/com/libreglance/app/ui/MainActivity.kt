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
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.core.content.ContextCompat
import com.libreglance.app.LibreGlanceApp
import com.libreglance.app.alarm.NotificationHelper
import com.libreglance.app.model.AlarmType
import com.libreglance.app.model.GlucoseReading
import com.libreglance.app.model.TrendArrow
import com.libreglance.app.service.GlucoseSyncService
import com.libreglance.app.service.SyncAlarmScheduler
import com.libreglance.app.ui.screens.DashboardScreen
import com.libreglance.app.ui.screens.SetupScreen
import com.libreglance.app.ui.screens.WatchAlarmScreen
import com.libreglance.app.ui.theme.BgDark
import com.libreglance.app.ui.theme.LibreGlanceTheme
import com.libreglance.app.ui.theme.SurfaceCard
import com.libreglance.app.widget.CompactGlucoseWidget
import com.libreglance.app.widget.GraphGlucoseWidget
import com.libreglance.app.widget.LargeSeniorWidget
import com.libreglance.app.widget.WidgetUpdater

class MainActivity : ComponentActivity() {

    private val resumeTick = mutableIntStateOf(0)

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
                        icon = { Icon(Icons.Default.Notifications, contentDescription = "Alarme & Uhr") },
                        label = { Text("Alarme & Uhr") }
                    )
                    NavigationBarItem(
                        selected = selectedTab == 2,
                        onClick = { selectedTab = 2 },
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
                    0 -> DashboardScreen(
                        state = state,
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
                        onPinCompactWidget = { patId -> requestPinWidget(CompactGlucoseWidget::class.java, patId) },
                        onPinGraphWidget = { patId -> requestPinWidget(GraphGlucoseWidget::class.java, patId) },
                        onPinSeniorWidget = { patId -> requestPinWidget(LargeSeniorWidget::class.java, patId) },
                        onStartDemo = {
                            requestNotificationPermissionIfNeeded()
                            store.loadDemoData(114)
                            store.updateConfig { it.copy(serviceEnabled = true, demoMode = true) }
                            GlucoseSyncService.start(this@MainActivity)
                            WidgetUpdater.updateAllWidgets(this@MainActivity)
                            Toast.makeText(this@MainActivity, "Demo-Daten geladen & Widgets aktualisiert", Toast.LENGTH_SHORT).show()
                        },
                        onOpenSetup = { selectedTab = 2 }
                    )

                    1 -> {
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

                    2 -> SetupScreen(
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
                        }
                    )
                }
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

    private fun requestPinWidget(widgetClass: Class<*>, patientId: String? = null) {
        val manager = AppWidgetManager.getInstance(this)
        val provider = ComponentName(this, widgetClass)
        if (manager.isRequestPinAppWidgetSupported) {
            LibreGlanceApp.instance.store.setPendingPinPatientId(patientId)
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
