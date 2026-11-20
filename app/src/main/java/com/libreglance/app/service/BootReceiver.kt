package com.libreglance.app.service

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.libreglance.app.LibreGlanceApp
import com.libreglance.app.widget.WidgetUpdater

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action ?: return
        if (action == Intent.ACTION_BOOT_COMPLETED || action == Intent.ACTION_MY_PACKAGE_REPLACED) {
            val cfg = LibreGlanceApp.instance.store.currentState().config
            if (cfg.serviceEnabled && (cfg.email.isNotBlank() || cfg.demoMode)) {
                GlucoseSyncService.start(context)
                SyncAlarmScheduler.scheduleNext(context, cfg.pollIntervalMinutes.coerceIn(1, 15) * 60_000L)
            }
            WidgetUpdater.updateAllWidgets(context)
        }
    }
}
