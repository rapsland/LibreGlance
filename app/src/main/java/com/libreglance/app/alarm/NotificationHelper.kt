package com.libreglance.app.alarm

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.media.RingtoneManager
import androidx.core.app.NotificationCompat
import androidx.core.graphics.drawable.IconCompat
import com.libreglance.app.R
import com.libreglance.app.model.AlarmType
import com.libreglance.app.model.AppState
import com.libreglance.app.model.GlucoseReading
import com.libreglance.app.model.WatchMessageFormatter
import com.libreglance.app.ui.MainActivity
import com.libreglance.app.widget.WidgetRenderer
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

/**
 * Manages separated notification channels designed for:
 *  1) Phone status-bar & lockscreen live glucose reading (silent, ongoing, local-only -> NEVER spams Smartwatch)
 *  2) High-priority glucose alarms (plain text, non-ongoing, non-local-only -> reliably mirrored
 *     by Smartwatch companion apps AND clearly readable on the phone lockscreen/banner)
 *  3) Optional 1-tap or periodic value push to Smartwatch
 */
object NotificationHelper {
    const val CHANNEL_LIVE = "live_glucose_status"
    const val CHANNEL_ALARM = "glucose_alarms_v2"
    const val CHANNEL_WATCH_PUSH = "watch_value_push"

    const val LIVE_NOTIFICATION_ID = 1001
    private val alarmNotificationSeq = AtomicInteger(2000)
    private val lastAlarmNotificationIds = ConcurrentHashMap<String, Int>()
    private val watchPushSeq = AtomicInteger(3000)
    private val lastWatchPushIds = ConcurrentHashMap<String, Int>()

    fun ensureChannels(context: Context) {
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

        // Clean up legacy channel that had a fixed system chime
        nm.deleteNotificationChannel("glucose_alarms")

        val liveChannel = NotificationChannel(
            CHANNEL_LIVE,
            context.getString(R.string.channel_live_name),
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = context.getString(R.string.channel_live_desc)
            setShowBadge(false)
            setSound(null, null)
            enableVibration(false)
            lockscreenVisibility = Notification.VISIBILITY_PUBLIC
        }

        // Silent IMPORTANCE_HIGH channel: Smartwatch companion apps mirror it to the Watch while
        // AlarmMediaPlayer controls exact phone vibration (e.g. 10s) & sound (e.g. 5s Low / 0s High).
        val alarmChannel = NotificationChannel(
            CHANNEL_ALARM,
            context.getString(R.string.channel_alarm_name),
            NotificationManager.IMPORTANCE_HIGH
        ).apply {
            description = context.getString(R.string.channel_alarm_desc)
            enableVibration(false)
            enableLights(true)
            setSound(null, null)
            lockscreenVisibility = Notification.VISIBILITY_PUBLIC
        }

        val watchPushChannel = NotificationChannel(
            CHANNEL_WATCH_PUSH,
            context.getString(R.string.channel_watch_push_name),
            NotificationManager.IMPORTANCE_DEFAULT
        ).apply {
            description = context.getString(R.string.channel_watch_push_desc)
            enableVibration(true)
            lockscreenVisibility = Notification.VISIBILITY_PUBLIC
        }

        nm.createNotificationChannel(liveChannel)
        nm.createNotificationChannel(alarmChannel)
        nm.createNotificationChannel(watchPushChannel)
    }

    fun buildLiveNotification(context: Context, state: AppState): Notification {
        ensureChannels(context)
        val reading = state.latestReading
        val unit = state.config.unit

        val openAppIntent = PendingIntent.getActivity(
            context,
            10,
            Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            },
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        val refreshIntent = PendingIntent.getBroadcast(
            context,
            11,
            Intent(context, AlarmActionReceiver::class.java).apply {
                action = AlarmActionReceiver.ACTION_REFRESH_NOW
            },
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        val title: String
        val body: String
        val builder = NotificationCompat.Builder(context, CHANNEL_LIVE)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setLocalOnly(true) // Critical: keeps silent live statusbar icon on phone only, never spams Smartwatch
            .setSilent(true)
            .setCategory(NotificationCompat.CATEGORY_STATUS)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setContentIntent(openAppIntent)
            .addAction(0, "Aktualisieren", refreshIntent)

        if (reading != null) {
            val valStr = unit.formatValue(reading.mgDl)
            val deltaStr = unit.formatDelta(reading.deltaMgDl)
            title = "$valStr ${unit.label} ${reading.trend.symbol}  (Δ $deltaStr)"
            val ageStr = reading.formattedAgeDe()
            val snoozeNote = if (state.isSnoozed()) " · Alarme pausiert" else ""
            val personPrefix = if (state.patients.size > 1 && state.config.patientName.isNotBlank()) {
                "${state.config.patientName} · "
            } else ""
            body = "${personPrefix}Libre 3 · $ageStr$snoozeNote"
            val iconBmp = WidgetRenderer.renderStatusBarValueBitmap(valStr)
            builder.setSmallIcon(IconCompat.createWithBitmap(iconBmp))
            builder.setWhen(reading.timestampMs)
            builder.setShowWhen(true)
        } else {
            title = "LibreGlance aktiv"
            body = state.statusMessage
            builder.setSmallIcon(R.drawable.ic_glucose_status)
        }

        return builder
            .setContentTitle(title)
            .setContentText(body)
            .build()
    }

    fun updateLiveNotification(context: Context, state: AppState) {
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.notify(LIVE_NOTIFICATION_ID, buildLiveNotification(context, state))
    }

    /**
     * Posts a high-priority, plain-text alarm notification optimized for BOTH the Android phone
     * (heads-up banner + lockscreen + snooze buttons) AND Smartwatches (via companion app mirroring).
     */
    fun postGlucoseAlarm(
        context: Context,
        alarmType: AlarmType,
        reading: GlucoseReading?,
        state: AppState,
        isTest: Boolean = false,
        personKey: String = "default",
        personName: String? = null
    ) {
        ensureChannels(context)
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val unit = state.config.unit

        val valueOnly = reading?.let { unit.formatValue(it.mgDl) } ?: "---"
        val watchText = WatchMessageFormatter.formatAlarm(
            alarmType = alarmType,
            reading = reading,
            unit = unit,
            thresholds = state.config.alarms,
            personName = personName
        )
        val title = watchText.title
        val body = watchText.body

        val badgeColor = when (alarmType) {
            AlarmType.VERY_LOW, AlarmType.VERY_HIGH -> 0xFFEF4444.toInt()
            AlarmType.LOW, AlarmType.HIGH, AlarmType.FALLING_FAST, AlarmType.RISING_FAST -> 0xFFF59E0B.toInt()
            else -> 0xFF94A3B8.toInt()
        }
        val largeBadge = WidgetRenderer.renderLargeValueBadgeBitmap(
            text = if (alarmType == AlarmType.STALE) "!" else valueOnly,
            accentColorArgb = badgeColor
        )

        val appCtx = context.applicationContext
        val key = personKey.ifBlank { "default" }
        val emitSingleAlarmNotification = {
            lastAlarmNotificationIds[key]?.let { prevId ->
                if (prevId > 0) nm.cancel(prevId)
            }
            val notifId = alarmNotificationSeq.incrementAndGet()
            lastAlarmNotificationIds[key] = notifId

            val openAppIntent = PendingIntent.getActivity(
                appCtx,
                notifId,
                Intent(appCtx, MainActivity::class.java).apply {
                    flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
                    if (key != "default") {
                        putExtra(MainActivity.EXTRA_PATIENT_ID, key)
                    }
                },
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
            )

            val snooze15 = PendingIntent.getBroadcast(
                appCtx,
                notifId + 10000,
                Intent(appCtx, AlarmActionReceiver::class.java).apply {
                    action = AlarmActionReceiver.ACTION_SNOOZE
                    putExtra(AlarmActionReceiver.EXTRA_SNOOZE_MIN, 15)
                    putExtra(AlarmActionReceiver.EXTRA_NOTIF_ID, notifId)
                },
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
            )

            val snooze30 = PendingIntent.getBroadcast(
                appCtx,
                notifId + 20000,
                Intent(appCtx, AlarmActionReceiver::class.java).apply {
                    action = AlarmActionReceiver.ACTION_SNOOZE
                    putExtra(AlarmActionReceiver.EXTRA_SNOOZE_MIN, 30)
                    putExtra(AlarmActionReceiver.EXTRA_NOTIF_ID, notifId)
                },
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
            )

            val dismiss = PendingIntent.getBroadcast(
                appCtx,
                notifId + 30000,
                Intent(appCtx, AlarmActionReceiver::class.java).apply {
                    action = AlarmActionReceiver.ACTION_DISMISS
                    putExtra(AlarmActionReceiver.EXTRA_NOTIF_ID, notifId)
                },
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
            )

            val notification = NotificationCompat.Builder(appCtx, CHANNEL_ALARM)
                .setSmallIcon(R.drawable.ic_glucose_status)
                .setLargeIcon(largeBadge)
                .setContentTitle(title)
                .setContentText(body)
                .setPriority(NotificationCompat.PRIORITY_MAX)
                .setCategory(NotificationCompat.CATEGORY_MESSAGE)
                .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
                .setWhen(System.currentTimeMillis())
                .setShowWhen(true)
                .setOngoing(false)
                .setAutoCancel(true)
                .setOnlyAlertOnce(false)
                .setLocalOnly(!state.config.alarms.watchForwardingEnabled)
                .setContentIntent(openAppIntent)
                .addAction(0, "15 Min Pause", snooze15)
                .addAction(0, "30 Min Pause", snooze30)
                .addAction(0, "OK", dismiss)
                .build()

            nm.notify(notifId, notification)
        }

        // Send immediate first pulse, then repeat every 2.5s so Smartwatch vibrates for ~vibrateSec
        emitSingleAlarmNotification()
        val (vibrateSec, _) = AlarmMediaPlayer.durationsFor(alarmType, state.config.alarms)
        if (state.config.alarms.watchForwardingEnabled && vibrateSec > 2) {
            AlarmMediaPlayer.scheduleWatchPulses(vibrateSec, emitSingleAlarmNotification)
        } else {
            AlarmMediaPlayer.cancelWatchPulses()
        }
        AlarmMediaPlayer.playForAlarm(appCtx, alarmType, state.config.alarms)
    }

    /**
     * Sends a senior-friendly notification (value + trend + optional HIGH/LOW status)
     * optimized for Smartwatch mirroring.
     */
    fun postWatchValueSnapshot(
        context: Context,
        state: AppState,
        readingOverride: GlucoseReading? = null,
        personKey: String = "default",
        personName: String? = null
    ) {
        val reading = readingOverride ?: state.latestReading ?: return
        ensureChannels(context)
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val unit = state.config.unit

        val key = personKey.ifBlank { "default" }
        lastWatchPushIds[key]?.let { prevId ->
            if (prevId > 0) nm.cancel(prevId)
        }
        val notifId = watchPushSeq.incrementAndGet()
        lastWatchPushIds[key] = notifId

        val openAppIntent = PendingIntent.getActivity(
            context,
            notifId,
            Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
                if (key != "default") {
                    putExtra(MainActivity.EXTRA_PATIENT_ID, key)
                }
            },
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        val valueOnly = unit.formatValue(reading.mgDl)
        val watchText = WatchMessageFormatter.formatSnapshot(
            reading = reading,
            unit = unit,
            thresholds = state.config.alarms,
            personName = personName
        )
        val accentColor = when {
            reading.isStale(staleMinutes = 10) -> 0xFF94A3B8.toInt()
            reading.mgDl <= state.config.alarms.veryLowMgDl || reading.mgDl >= state.config.alarms.veryHighMgDl -> 0xFFEF4444.toInt()
            reading.mgDl <= state.config.alarms.lowMgDl || reading.mgDl >= state.config.alarms.highMgDl -> 0xFFF59E0B.toInt()
            else -> 0xFF22C55E.toInt()
        }
        val largeBadge = WidgetRenderer.renderLargeValueBadgeBitmap(
            text = valueOnly,
            accentColorArgb = accentColor
        )

        val notification = NotificationCompat.Builder(context, CHANNEL_WATCH_PUSH)
            .setSmallIcon(R.drawable.ic_glucose_status)
            .setLargeIcon(largeBadge)
            .setContentTitle(watchText.title)
            .setContentText(watchText.body)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_MESSAGE)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setWhen(System.currentTimeMillis())
            .setShowWhen(true)
            .setOngoing(false)
            .setAutoCancel(true)
            .setOnlyAlertOnce(false)
            .setLocalOnly(false)
            .setContentIntent(openAppIntent)
            .build()

        nm.notify(notifId, notification)
    }

    fun cancelNotification(context: Context, notifId: Int) {
        if (notifId <= 0) return
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.cancel(notifId)
    }
}
