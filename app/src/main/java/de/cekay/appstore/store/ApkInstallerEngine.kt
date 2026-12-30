package de.cekay.appstore.store

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import de.cekay.appstore.logging.LogLevel
import de.cekay.appstore.logging.RemoteDebugLogger
import java.io.File
import java.io.FileInputStream

sealed class InstallDispatchOutcome {
    data object NeedsUnknownSourcesPermission : InstallDispatchOutcome()
    data object SessionCommitted : InstallDispatchOutcome()
    data object ClassicInstallerLaunched : InstallDispatchOutcome()
    data class Failed(val reason: String) : InstallDispatchOutcome()
}

object ApkInstallerEngine {

    fun canInstallPackages(context: Context): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            context.packageManager.canRequestPackageInstalls()
        } else {
            true
        }
    }

    fun openUnknownSourcesSettings(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val intent = Intent(
                Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                Uri.parse("package:${context.packageName}")
            ).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
        }
    }

    fun launchPackageUninstall(context: Context, targetPackageName: String): Boolean {
        if (targetPackageName.isBlank()) return false
        return try {
            val intent = Intent(Intent.ACTION_DELETE).apply {
                data = Uri.parse("package:$targetPackageName")
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
            true
        } catch (t: Throwable) {
            RemoteDebugLogger.log(
                LogLevel.ERROR,
                "Uninstall",
                "Deinstallation für $targetPackageName konnte nicht gestartet werden: ${t.message}"
            )
            false
        }
    }

    fun openSystemAppDetails(context: Context, targetPackageName: String) {
        if (targetPackageName.isBlank()) return
        try {
            val intent = Intent(
                Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                Uri.parse("package:$targetPackageName")
            ).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
        } catch (_: Throwable) {
        }
    }

    fun launchInstalledApp(context: Context, targetPackageName: String): Boolean {
        if (targetPackageName.isBlank()) return false
        return try {
            val launchIntent = context.packageManager.getLaunchIntentForPackage(targetPackageName)
                ?: return false
            launchIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(launchIntent)
            true
        } catch (t: Throwable) {
            RemoteDebugLogger.log(
                LogLevel.WARN,
                "Launcher",
                "App $targetPackageName konnte nicht geöffnet werden: ${t.message}"
            )
            false
        }
    }

    fun installApkViaSessionOrFallback(
        context: Context,
        appId: String,
        targetPackageName: String,
        apkFile: File,
        forceClassicViewIntent: Boolean = false
    ): InstallDispatchOutcome {
        if (!apkFile.exists() || apkFile.length() == 0L) {
            return InstallDispatchOutcome.Failed("Heruntergeladene APK-Datei fehlt oder ist leer.")
        }
        if (!canInstallPackages(context)) {
            openUnknownSourcesSettings(context)
            return InstallDispatchOutcome.NeedsUnknownSourcesPermission
        }
        if (forceClassicViewIntent) {
            return launchClassicFileProviderInstaller(context, apkFile)
        }

        return try {
            val packageInstaller = context.packageManager.packageInstaller
            val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
                if (targetPackageName.isNotBlank()) {
                    setAppPackageName(targetPackageName)
                }
                setSize(apkFile.length())
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    // Enables 1-Tap silent background updates on Android 12+ for apps installed by CeKay AppStore
                    setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
                }
            }

            val sessionId = packageInstaller.createSession(params)
            packageInstaller.openSession(sessionId).use { session ->
                FileInputStream(apkFile).use { input ->
                    session.openWrite("base.apk", 0, apkFile.length()).use { output ->
                        input.copyTo(output, bufferSize = 32 * 1024)
                        session.fsync(output)
                    }
                }

                // Explicit component Intent satisfies Android 14+ (targetSdk 35) FLAG_MUTABLE security check
                val callbackIntent = Intent(context, InstallResultReceiver::class.java).apply {
                    action = InstallResultReceiver.ACTION_INSTALL_RESULT
                    putExtra(InstallResultReceiver.EXTRA_APP_ID, appId)
                    putExtra(InstallResultReceiver.EXTRA_PACKAGE_NAME, targetPackageName)
                }
                val pendingFlags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE
                } else {
                    PendingIntent.FLAG_UPDATE_CURRENT
                }
                val pendingIntent = PendingIntent.getBroadcast(
                    context,
                    sessionId,
                    callbackIntent,
                    pendingFlags
                )
                session.commit(pendingIntent.intentSender)
            }
            RemoteDebugLogger.log(
                LogLevel.INFO,
                "Installer",
                "PackageInstaller Session #$sessionId gestartet für $targetPackageName (${apkFile.length() / 1024} KB)"
            )
            InstallDispatchOutcome.SessionCommitted
        } catch (t: Throwable) {
            RemoteDebugLogger.log(
                LogLevel.WARN,
                "Installer",
                "PackageInstaller Session fehlgeschlagen (${t.message}), weiche auf FileProvider-Installer aus..."
            )
            launchClassicFileProviderInstaller(context, apkFile)
        }
    }

    fun launchClassicFileProviderInstaller(
        context: Context,
        apkFile: File
    ): InstallDispatchOutcome {
        return try {
            val apkUri = FileProvider.getUriForFile(
                context,
                "${context.packageName}.fileprovider",
                apkFile
            )
            val installIntent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(apkUri, "application/vnd.android.package-archive")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(installIntent)
            InstallDispatchOutcome.ClassicInstallerLaunched
        } catch (t: Throwable) {
            InstallDispatchOutcome.Failed(t.message ?: "System-Installer konnte nicht geöffnet werden.")
        }
    }
}
