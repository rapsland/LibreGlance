package com.libreglance.app.service

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.content.ContextCompat
import com.libreglance.app.LibreGlanceApp
import com.libreglance.app.data.WatchHubBroadcaster

/**
 * Responds to pull requests from `de.rapsland.huaweiwatch` by broadcasting the latest
 * cached glucose snapshot immediately and optionally triggering a throttled live sync.
 */
class WatchHubSyncReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent?) {
        if (intent?.action != ACTION_WATCH_HUB_REQUEST) return
        val store = LibreGlanceApp.instance.store
        val state = store.currentState()
        WatchHubBroadcaster.broadcastState(context, state)

        val forceNetwork = intent.getBooleanExtra("forceNetwork", false)
        val staleMs = System.currentTimeMillis() - state.lastSyncMs
        if (forceNetwork && state.config.serviceEnabled && staleMs > NETWORK_THROTTLE_MS) {
            val syncIntent = Intent(context, GlucoseSyncService::class.java).apply {
                action = GlucoseSyncService.ACTION_SYNC_NOW
            }
            runCatching { ContextCompat.startForegroundService(context, syncIntent) }
        }
    }

    companion object {
        const val ACTION_WATCH_HUB_REQUEST = "com.libreglance.app.ACTION_WATCH_HUB_REQUEST"
        private const val NETWORK_THROTTLE_MS = 90_000L
    }
}
