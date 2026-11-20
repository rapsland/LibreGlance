package com.libreglance.app

import android.app.Application
import com.libreglance.app.alarm.NotificationHelper
import com.libreglance.app.data.GlucoseStore
import com.libreglance.app.data.LibreLinkUpClient

class LibreGlanceApp : Application() {
    lateinit var store: GlucoseStore
        private set
    val client: LibreLinkUpClient = LibreLinkUpClient()

    override fun onCreate() {
        super.onCreate()
        instance = this
        store = GlucoseStore(this)
        NotificationHelper.ensureChannels(this)
    }

    companion object {
        @Volatile
        lateinit var instance: LibreGlanceApp
            private set
    }
}
