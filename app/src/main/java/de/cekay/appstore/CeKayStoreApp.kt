package de.cekay.appstore

import android.app.Application
import de.cekay.appstore.logging.RemoteDebugLogger

class CeKayStoreApp : Application() {
    override fun onCreate() {
        super.onCreate()
        RemoteDebugLogger.init(this)
    }
}
