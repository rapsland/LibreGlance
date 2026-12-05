package com.libreglance.app.service

import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import androidx.core.content.ContextCompat
import com.libreglance.app.LibreGlanceApp
import com.libreglance.app.alarm.AlarmEvaluator
import com.libreglance.app.alarm.NotificationHelper
import com.libreglance.app.data.ExternalGlucoseBroadcaster
import com.libreglance.app.data.LibreLinkUpClient
import com.libreglance.app.data.WatchHubBroadcaster
import com.libreglance.app.model.ConnectionState
import com.libreglance.app.model.GlucosePoint
import com.libreglance.app.model.GlucoseReading
import com.libreglance.app.model.PatientInfo
import com.libreglance.app.model.PatientSnapshot
import com.libreglance.app.widget.WidgetUpdater
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean

/**
 * 24/7 Doze-resilient foreground service for FreeStyle Libre 3:
 *  - Hybrid scheduler: coroutine loop while awake + AlarmManager ELAPSED_REALTIME_WAKEUP
 *    so Samsung One UI / Android Deep Doze never stalls overnight polling.
 *  - Short partial WakeLock during each sync so network & Smartwatch alarm dispatch
 *    always complete even when the screen is off.
 *  - NetworkCallback triggers immediate recovery sync when Wi-Fi / mobile data returns.
 */
class GlucoseSyncService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var loopJob: Job? = null
    private val syncInFlight = AtomicBoolean(false)
    @Volatile
    private var lastAttemptMs: Long = 0L
    private val rateLimitBackoffByAccount = ConcurrentHashMap<String, Long>()

    private var networkCallbackRegistered = false
    private val networkCallback = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) {
            val state = LibreGlanceApp.instance.store.currentState()
            if (state.config.serviceEnabled && state.connectionState == ConnectionState.NO_INTERNET) {
                scope.launch { performSingleSync(force = true) }
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        startAsForeground()
        registerNetworkRecoveryCallback()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        startAsForeground()
        when (intent?.action) {
            ACTION_STOP -> {
                LibreGlanceApp.instance.store.updateConfig { it.copy(serviceEnabled = false) }
                SyncAlarmScheduler.cancel(this)
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
                return START_NOT_STICKY
            }
            ACTION_SYNC_NOW -> {
                scope.launch { performSingleSync(force = true) }
            }
            ACTION_ALARM_WAKEUP -> {
                scope.launch { performSingleSync(force = false) }
            }
        }
        ensurePollingLoop()
        scheduleNextDozeWakeup()
        return START_STICKY
    }

    override fun onDestroy() {
        unregisterNetworkRecoveryCallback()
        loopJob?.cancel()
        scope.cancel()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun startAsForeground() {
        val state = LibreGlanceApp.instance.store.currentState()
        val notification = NotificationHelper.buildLiveNotification(this, state)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(
                NotificationHelper.LIVE_NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
            )
        } else {
            startForeground(NotificationHelper.LIVE_NOTIFICATION_ID, notification)
        }
    }

    private fun ensurePollingLoop() {
        if (loopJob?.isActive == true) return
        loopJob = scope.launch {
            while (isActive) {
                performSingleSync(force = false)
                val pollMin = LibreGlanceApp.instance.store.currentState()
                    .config.pollIntervalMinutes.coerceIn(1, 15)
                delay(pollMin * 60_000L)
            }
        }
    }

    private fun scheduleNextDozeWakeup() {
        val cfg = LibreGlanceApp.instance.store.currentState().config
        if (!cfg.serviceEnabled) {
            SyncAlarmScheduler.cancel(this)
            return
        }
        val intervalMs = cfg.pollIntervalMinutes.coerceIn(1, 15) * 60_000L
        SyncAlarmScheduler.scheduleNext(this, intervalMs)
    }

    private fun performSingleSync(force: Boolean) {
        val nowCheck = System.currentTimeMillis()
        // Prevent double-fetching when coroutine loop and AlarmManager fire back-to-back
        if (!force && nowCheck - lastAttemptMs < 40_000L) {
            scheduleNextDozeWakeup()
            return
        }
        if (!syncInFlight.compareAndSet(false, true)) return

        val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
        val wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "LibreGlance:SyncLock")
        try {
            wakeLock.acquire(25_000L)
            lastAttemptMs = System.currentTimeMillis()
            executeSyncLocked(force)
        } finally {
            syncInFlight.set(false)
            scheduleNextDozeWakeup()
            if (wakeLock.isHeld) {
                try {
                    wakeLock.release()
                } catch (_: Exception) {
                }
            }
        }
    }

    private fun executeSyncLocked(force: Boolean) {
        val app = LibreGlanceApp.instance
        val store = app.store
        val state = store.currentState()
        val cfg = state.config
        val now = System.currentTimeMillis()

        if (cfg.demoMode) {
            val refreshedState = store.currentState()
            WatchHubBroadcaster.broadcastState(this, refreshedState)
            NotificationHelper.updateLiveNotification(this, refreshedState)
            WidgetUpdater.updateAllWidgets(this)
            return
        }

        val accounts = cfg.effectiveAccounts()
        if (accounts.isEmpty()) {
            store.updateConnectionStatus(ConnectionState.IDLE, "Bitte LibreLinkUp Zugangsdaten eingeben")
            NotificationHelper.updateLiveNotification(this, store.currentState())
            WidgetUpdater.updateAllWidgets(this)
            return
        }

        if (!hasInternetConnection()) {
            store.updateConnectionStatus(ConnectionState.NO_INTERNET, "Keine Internetverbindung")
            evaluateAlarmsAndWatchPush(now)
            NotificationHelper.updateLiveNotification(this, store.currentState())
            WidgetUpdater.updateAllWidgets(this)
            return
        }

        store.updateConnectionStatus(ConnectionState.CONNECTING, "Lade Libre 3 Daten…")

        val boundWidgetPatientIds = store.getAllBoundWidgetPatientIds()
        val combinedPatients = LinkedHashMap<String, PatientInfo>()
        val combinedData = LinkedHashMap<String, Pair<GlucoseReading, List<GlucosePoint>>>()
        val successRegions = LinkedHashSet<String>()
        val errors = ArrayList<String>()
        var successAccounts = 0

        for (account in accounts) {
            val backoffUntil = rateLimitBackoffByAccount[account.id] ?: 0L
            if (!force && now < backoffUntil) {
                continue
            }

            val session = store.loadSession(account.id)
            val outcome = app.client.fetchLatest(
                email = account.email,
                password = account.password,
                initialSession = session,
                preferredPatientId = cfg.patientId,
                autoAcceptTou = account.autoAcceptTou,
                nowMs = now,
                additionalPatientIds = boundWidgetPatientIds
            )

            when (outcome) {
                is LibreLinkUpClient.FetchOutcome.Success -> {
                    successAccounts++
                    store.saveSession(outcome.session, account.id)
                    if (outcome.session.region.isNotBlank()) {
                        successRegions.add(outcome.session.region.uppercase())
                    }
                    for (p in outcome.patients) {
                        combinedPatients[p.id] = p.copy(accountId = account.id)
                    }
                    combinedData.putAll(outcome.patientData)
                }
                is LibreLinkUpClient.FetchOutcome.Error -> {
                    store.saveSession(outcome.session, account.id)
                    if (outcome.isRateLimited) {
                        rateLimitBackoffByAccount[account.id] = now + 5 * 60_000L
                    }
                    errors.add("${account.displayLabel()}: ${outcome.message}")
                }
            }
        }

        if (successAccounts > 0 && combinedPatients.isNotEmpty()) {
            val allPatientsList = combinedPatients.values.toList()
            val primaryPatient = allPatientsList.firstOrNull { it.id == cfg.patientId && combinedData.containsKey(it.id) }
                ?: allPatientsList.firstOrNull { combinedData.containsKey(it.id) }
                ?: allPatientsList.first()
            val primaryPair = combinedData[primaryPatient.id]

            val statusMsg = when {
                accounts.size > 1 && errors.isEmpty() ->
                    "Verbunden (${accounts.size} Konten · ${allPatientsList.size} Sensoren)"
                accounts.size > 1 && errors.isNotEmpty() ->
                    "Teilweise verbunden ($successAccounts/${accounts.size} Konten)"
                successRegions.isNotEmpty() ->
                    "Verbunden (${successRegions.joinToString("/")})"
                else -> "Verbunden"
            }

            if (primaryPair != null) {
                store.saveReadingAndHistory(
                    reading = primaryPair.first,
                    graphPoints = primaryPair.second,
                    patients = allPatientsList,
                    selectedPatient = primaryPatient,
                    connectionState = ConnectionState.CONNECTED,
                    statusMessage = statusMsg,
                    allPatientData = combinedData
                )
            }
        } else if (errors.isNotEmpty()) {
            store.updateConnectionStatus(ConnectionState.ERROR, errors.first())
        }

        evaluateAlarmsAndWatchPush(System.currentTimeMillis())
        val updatedState = store.currentState()
        if (updatedState.config.alarms.externalBroadcastEnabled) {
            updatedState.latestReading?.let { latest ->
                ExternalGlucoseBroadcaster.broadcastReading(
                    context = this,
                    reading = latest,
                    patientName = updatedState.config.patientName
                )
            }
        }
        WatchHubBroadcaster.broadcastState(this, updatedState)
        NotificationHelper.updateLiveNotification(this, updatedState)
        WidgetUpdater.updateAllWidgets(this)
    }

    private fun evaluateAlarmsAndWatchPush(nowMs: Long) {
        val store = LibreGlanceApp.instance.store
        val state = store.currentState()
        val alarms = state.config.alarms

        val targets: List<PatientSnapshot> = if (alarms.monitorAllPatients && state.patients.size > 1) {
            state.patients.mapNotNull { p -> state.patientSnapshots[p.id] }
        } else {
            listOfNotNull(state.snapshotForPatient(state.config.patientId))
        }
        if (targets.isEmpty()) return

        val showPersonName = state.patients.size > 1
        var watchDispatches = 0

        for (snap in targets) {
            val patId = snap.patient.id
            val personLabel = if (showPersonName) snap.patient.displayName.ifBlank { null } else null

            val decision = AlarmEvaluator.evaluate(
                reading = snap.latestReading,
                thresholds = alarms,
                lastAlarmType = store.getLastAlarmType(patId),
                lastAlarmTimeMs = store.getLastAlarmTimeMs(patId),
                snoozeUntilMs = state.snoozeUntilMs,
                nowMs = nowMs
            )
            if (decision.shouldNotify) {
                if (watchDispatches > 0) {
                    try {
                        Thread.sleep(1500L)
                    } catch (_: InterruptedException) {
                    }
                }
                store.recordAlarmFired(decision.type, nowMs, patId)
                if (alarms.watchForwardingEnabled) {
                    store.recordWatchPush(nowMs, patId)
                }
                NotificationHelper.postGlucoseAlarm(
                    context = this,
                    alarmType = decision.type,
                    reading = snap.latestReading,
                    state = state,
                    personKey = patId,
                    personName = personLabel
                )
                watchDispatches++
                continue
            }

            // Optional automatic periodic glucose push to Smartwatch (5 / 10 / 15 / 30 min)
            if (AlarmEvaluator.shouldSendPeriodicWatchPush(
                    reading = snap.latestReading,
                    thresholds = alarms,
                    lastPushMs = store.getLastWatchPushMs(patId),
                    nowMs = nowMs
                )
            ) {
                if (watchDispatches > 0) {
                    try {
                        Thread.sleep(1500L)
                    } catch (_: InterruptedException) {
                    }
                }
                store.recordWatchPush(nowMs, patId)
                NotificationHelper.postWatchValueSnapshot(
                    context = this,
                    state = state,
                    readingOverride = snap.latestReading,
                    personKey = patId,
                    personName = personLabel
                )
                watchDispatches++
            }
        }
    }

    private fun hasInternetConnection(): Boolean {
        val cm = getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager? ?: return false
        val network = cm.activeNetwork ?: return false
        val caps = cm.getNetworkCapabilities(network) ?: return false
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
            caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
    }

    private fun registerNetworkRecoveryCallback() {
        try {
            val cm = getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager? ?: return
            cm.registerDefaultNetworkCallback(networkCallback)
            networkCallbackRegistered = true
        } catch (_: Exception) {
        }
    }

    private fun unregisterNetworkRecoveryCallback() {
        if (!networkCallbackRegistered) return
        try {
            val cm = getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager? ?: return
            cm.unregisterNetworkCallback(networkCallback)
            networkCallbackRegistered = false
        } catch (_: Exception) {
        }
    }

    companion object {
        const val ACTION_START = "com.libreglance.app.SERVICE_START"
        const val ACTION_SYNC_NOW = "com.libreglance.app.SERVICE_SYNC_NOW"
        const val ACTION_ALARM_WAKEUP = "com.libreglance.app.SERVICE_ALARM_WAKEUP"
        const val ACTION_STOP = "com.libreglance.app.SERVICE_STOP"

        fun start(context: Context) {
            val intent = Intent(context, GlucoseSyncService::class.java).apply {
                action = ACTION_START
            }
            ContextCompat.startForegroundService(context, intent)
        }

        fun triggerSyncNow(context: Context) {
            val intent = Intent(context, GlucoseSyncService::class.java).apply {
                action = ACTION_SYNC_NOW
            }
            ContextCompat.startForegroundService(context, intent)
        }

        fun triggerAlarmWakeup(context: Context) {
            val intent = Intent(context, GlucoseSyncService::class.java).apply {
                action = ACTION_ALARM_WAKEUP
            }
            ContextCompat.startForegroundService(context, intent)
        }

        fun stop(context: Context) {
            SyncAlarmScheduler.cancel(context)
            val intent = Intent(context, GlucoseSyncService::class.java).apply {
                action = ACTION_STOP
            }
            context.startService(intent)
        }
    }
}
