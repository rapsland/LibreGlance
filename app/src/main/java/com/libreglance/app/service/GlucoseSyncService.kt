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
import com.libreglance.app.data.LibreLinkUpClient
import com.libreglance.app.model.ConnectionState
import com.libreglance.app.widget.WidgetUpdater
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicBoolean

/**
 * 24/7 Doze-resilient foreground service for FreeStyle Libre 3:
 *  - Hybrid scheduler: coroutine loop while awake + AlarmManager ELAPSED_REALTIME_WAKEUP
 *    so Samsung One UI / Android Deep Doze never stalls overnight polling.
 *  - Short partial WakeLock during each sync so network & Redmi Watch 5 alarm dispatch
 *    always complete even when the screen is off.
 *  - NetworkCallback triggers immediate recovery sync when Wi-Fi / mobile data returns.
 */
class GlucoseSyncService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var loopJob: Job? = null
    private val syncInFlight = AtomicBoolean(false)
    @Volatile
    private var lastAttemptMs: Long = 0L
    @Volatile
    private var rateLimitBackoffUntilMs: Long = 0L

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
            NotificationHelper.updateLiveNotification(this, refreshedState)
            WidgetUpdater.updateAllWidgets(this)
            return
        }

        if (cfg.email.isBlank() || cfg.password.isBlank()) {
            store.updateConnectionStatus(ConnectionState.IDLE, "Bitte LibreLinkUp Zugangsdaten eingeben")
            NotificationHelper.updateLiveNotification(this, store.currentState())
            WidgetUpdater.updateAllWidgets(this)
            return
        }

        if (!force && now < rateLimitBackoffUntilMs) {
            evaluateAlarmsAndWatchPush(now)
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

        val session = store.loadSession()
        val outcome = app.client.fetchLatest(
            email = cfg.email,
            password = cfg.password,
            initialSession = session,
            preferredPatientId = cfg.patientId,
            autoAcceptTou = cfg.autoAcceptTou,
            nowMs = now
        )

        when (outcome) {
            is LibreLinkUpClient.FetchOutcome.Success -> {
                store.saveSession(outcome.session)
                val statusMsg = if (outcome.session.region.isNotBlank()) {
                    "Verbunden (${outcome.session.region.uppercase()})"
                } else {
                    "Verbunden"
                }
                store.saveReadingAndHistory(
                    reading = outcome.latestReading,
                    graphPoints = outcome.graphPoints,
                    patients = outcome.patients,
                    selectedPatient = outcome.selectedPatient,
                    connectionState = ConnectionState.CONNECTED,
                    statusMessage = statusMsg
                )
            }
            is LibreLinkUpClient.FetchOutcome.Error -> {
                store.saveSession(outcome.session)
                if (outcome.isRateLimited) {
                    rateLimitBackoffUntilMs = now + 5 * 60_000L
                }
                store.updateConnectionStatus(ConnectionState.ERROR, outcome.message)
            }
        }

        evaluateAlarmsAndWatchPush(System.currentTimeMillis())
        val updatedState = store.currentState()
        NotificationHelper.updateLiveNotification(this, updatedState)
        WidgetUpdater.updateAllWidgets(this)
    }

    private fun evaluateAlarmsAndWatchPush(nowMs: Long) {
        val store = LibreGlanceApp.instance.store
        val state = store.currentState()
        val decision = AlarmEvaluator.evaluate(
            reading = state.latestReading,
            thresholds = state.config.alarms,
            lastAlarmType = store.getLastAlarmType(),
            lastAlarmTimeMs = store.getLastAlarmTimeMs(),
            snoozeUntilMs = state.snoozeUntilMs,
            nowMs = nowMs
        )
        if (decision.shouldNotify) {
            store.recordAlarmFired(decision.type, nowMs)
            NotificationHelper.postGlucoseAlarm(
                context = this,
                alarmType = decision.type,
                reading = state.latestReading,
                state = state
            )
            return
        }

        // Optional periodic non-alarm status push to Redmi Watch 5 (off by default)
        val periodicMin = state.config.alarms.periodicWatchPushMinutes
        if (periodicMin > 0 && state.config.alarms.watchForwardingEnabled && state.latestReading != null) {
            val lastPush = store.getLastWatchPushMs()
            if (nowMs - lastPush >= periodicMin * 60_000L) {
                store.recordWatchPush(nowMs)
                NotificationHelper.postWatchValueSnapshot(this, state)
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
