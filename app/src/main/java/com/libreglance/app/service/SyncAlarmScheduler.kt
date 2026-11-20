package com.libreglance.app.service

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.PowerManager
import android.os.SystemClock
import com.libreglance.app.LibreGlanceApp

/**
 * Schedules Doze-resilient ELAPSED_REALTIME_WAKEUP alarms so Libre 3 polling
 * and blood glucose alarms stay reliable overnight on Samsung One UI / Android Doze.
 */
object SyncAlarmScheduler {
    private const val REQUEST_CODE_WAKEUP = 7001
    const val ACTION_ALARM_WAKEUP = "com.libreglance.app.ACTION_ALARM_WAKEUP"

    fun canUseExactAlarms(context: Context): Boolean {
        val am = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            am.canScheduleExactAlarms()
        } else {
            true
        }
    }

    fun scheduleNext(context: Context, delayMs: Long) {
        val am = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val triggerAt = SystemClock.elapsedRealtime() + delayMs.coerceAtLeast(30_000L)
        val pi = buildPendingIntent(context)

        try {
            if (canUseExactAlarms(context)) {
                am.setExactAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, triggerAt, pi)
            } else {
                am.setAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, triggerAt, pi)
            }
        } catch (_: SecurityException) {
            am.setAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, triggerAt, pi)
        }
    }

    fun cancel(context: Context) {
        val am = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        am.cancel(buildPendingIntent(context))
    }

    private fun buildPendingIntent(context: Context): PendingIntent {
        val intent = Intent(context, SyncAlarmReceiver::class.java).apply {
            action = ACTION_ALARM_WAKEUP
        }
        return PendingIntent.getBroadcast(
            context,
            REQUEST_CODE_WAKEUP,
            intent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
    }
}

class SyncAlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        if (intent?.action != SyncAlarmScheduler.ACTION_ALARM_WAKEUP) return
        val cfg = LibreGlanceApp.instance.store.currentState().config
        if (!cfg.serviceEnabled) {
            SyncAlarmScheduler.cancel(context)
            return
        }

        // Briefly hold a WakeLock to guarantee handoff to the foreground service during Deep Doze
        val pm = context.getSystemService(Context.POWER_SERVICE) as PowerManager
        val wl = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "LibreGlance:AlarmHandoff")
        try {
            wl.acquire(15_000L)
            GlucoseSyncService.triggerAlarmWakeup(context)
        } finally {
            if (wl.isHeld) {
                try {
                    wl.release()
                } catch (_: Exception) {
                }
            }
        }
    }
}
