package com.libreglance.app.alarm

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.libreglance.app.LibreGlanceApp
import com.libreglance.app.service.GlucoseSyncService
import com.libreglance.app.widget.WidgetUpdater

class AlarmActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action ?: return
        val store = LibreGlanceApp.instance.store

        when (action) {
            ACTION_SNOOZE -> {
                val mins = intent.getIntExtra(EXTRA_SNOOZE_MIN, 15)
                val notifId = intent.getIntExtra(EXTRA_NOTIF_ID, -1)
                AlarmMediaPlayer.stop()
                store.setSnoozeMinutes(mins)
                NotificationHelper.cancelNotification(context, notifId)
                NotificationHelper.updateLiveNotification(context, store.currentState())
            }
            ACTION_DISMISS -> {
                val notifId = intent.getIntExtra(EXTRA_NOTIF_ID, -1)
                AlarmMediaPlayer.stop()
                NotificationHelper.cancelNotification(context, notifId)
            }
            ACTION_REFRESH_NOW -> {
                GlucoseSyncService.triggerSyncNow(context)
                WidgetUpdater.updateAllWidgets(context)
            }
        }
    }

    companion object {
        const val ACTION_SNOOZE = "com.libreglance.app.ACTION_SNOOZE"
        const val ACTION_DISMISS = "com.libreglance.app.ACTION_DISMISS"
        const val ACTION_REFRESH_NOW = "com.libreglance.app.ACTION_REFRESH_NOW"

        const val EXTRA_SNOOZE_MIN = "extra_snooze_min"
        const val EXTRA_NOTIF_ID = "extra_notif_id"
    }
}
