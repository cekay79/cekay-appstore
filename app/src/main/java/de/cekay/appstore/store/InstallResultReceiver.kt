package de.cekay.appstore.store

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.os.Build
import de.cekay.appstore.logging.LogLevel
import de.cekay.appstore.logging.RemoteDebugLogger
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow

data class PackageInstallSessionEvent(
    val appId: String,
    val packageName: String,
    val status: Int,
    val statusMessage: String
)

class InstallResultReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)
        val statusMessage = intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE).orEmpty()
        val appId = intent.getStringExtra(EXTRA_APP_ID).orEmpty()
        val pkgName = intent.getStringExtra(EXTRA_PACKAGE_NAME)
            ?: intent.getStringExtra(PackageInstaller.EXTRA_PACKAGE_NAME)
            .orEmpty()

        if (status == PackageInstaller.STATUS_PENDING_USER_ACTION) {
            val confirmIntent: Intent? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                intent.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java)
            } else {
                @Suppress("DEPRECATION")
                intent.getParcelableExtra(Intent.EXTRA_INTENT)
            }
            if (confirmIntent != null) {
                try {
                    confirmIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    context.startActivity(confirmIntent)
                    RemoteDebugLogger.log(
                        LogLevel.INFO,
                        "Installer",
                        "Android Bestätigungsdialog geöffnet für $pkgName"
                    )
                } catch (t: Throwable) {
                    RemoteDebugLogger.log(
                        LogLevel.ERROR,
                        "Installer",
                        "Konnte Bestätigungsdialog für $pkgName nicht öffnen: ${t.message}"
                    )
                    _events.tryEmit(
                        PackageInstallSessionEvent(
                            appId = appId,
                            packageName = pkgName,
                            status = PackageInstaller.STATUS_FAILURE,
                            statusMessage = t.message ?: "Bestätigungsdialog blockiert"
                        )
                    )
                }
                return
            }
        }

        RemoteDebugLogger.log(
            level = if (status == PackageInstaller.STATUS_SUCCESS) LogLevel.INFO else LogLevel.WARN,
            tag = "Installer",
            message = "PackageInstaller Ergebnis für $pkgName (status=$status): $statusMessage"
        )
        _events.tryEmit(
            PackageInstallSessionEvent(
                appId = appId,
                packageName = pkgName,
                status = status,
                statusMessage = statusMessage
            )
        )
    }

    companion object {
        const val ACTION_INSTALL_RESULT = "de.cekay.appstore.ACTION_INSTALL_RESULT"
        const val EXTRA_APP_ID = "extra_app_id"
        const val EXTRA_PACKAGE_NAME = "extra_target_package_name"

        private val _events = MutableSharedFlow<PackageInstallSessionEvent>(extraBufferCapacity = 32)
        val events: SharedFlow<PackageInstallSessionEvent> = _events.asSharedFlow()
    }
}
