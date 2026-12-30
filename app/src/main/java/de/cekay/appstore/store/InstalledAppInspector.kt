package de.cekay.appstore.store

import android.content.Context
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.os.Build
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.core.content.pm.PackageInfoCompat
import de.cekay.appstore.model.ApkArchiveMetadata
import de.cekay.appstore.model.InstalledPackageInfo
import java.io.File
import java.security.MessageDigest
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

object InstalledAppInspector {

    private data class CachedIcon(val lastUpdateTimeMs: Long, val bitmap: ImageBitmap)
    private val iconCache = ConcurrentHashMap<String, CachedIcon>()

    fun inspectInstalledPackage(context: Context, packageName: String): InstalledPackageInfo? {
        if (packageName.isBlank()) return null
        val pm = context.packageManager
        val pkgInfo = try {
            getPackageInfoCompat(pm, packageName)
        } catch (_: PackageManager.NameNotFoundException) {
            return null
        } catch (_: Throwable) {
            return null
        }

        val versionCode = PackageInfoCompat.getLongVersionCode(pkgInfo)
        val versionName = pkgInfo.versionName?.takeIf { it.isNotBlank() } ?: "?"
        val appInfo = pkgInfo.applicationInfo
        val label = try {
            appInfo?.loadLabel(pm)?.toString()?.trim().orEmpty().ifBlank { packageName }
        } catch (_: Throwable) {
            packageName
        }

        val cached = iconCache[packageName]
        val iconBitmap = if (cached != null && cached.lastUpdateTimeMs == pkgInfo.lastUpdateTime) {
            cached.bitmap
        } else {
            val loaded = try {
                appInfo?.loadIcon(pm)?.let { drawableToImageBitmap(it) }
            } catch (_: Throwable) {
                null
            }
            if (loaded != null) {
                iconCache[packageName] = CachedIcon(pkgInfo.lastUpdateTime, loaded)
            }
            loaded
        }

        val certSha256 = extractSigningCertSha256(pkgInfo)
        val installerPkg = resolveInstallerPackageName(pm, packageName)
        val canLaunch = try {
            pm.getLaunchIntentForPackage(packageName) != null
        } catch (_: Throwable) {
            false
        }

        return InstalledPackageInfo(
            packageName = packageName,
            versionCode = versionCode,
            versionName = versionName,
            installedLabel = label,
            certSha256 = certSha256,
            firstInstallTimeMs = pkgInfo.firstInstallTime,
            lastUpdateTimeMs = pkgInfo.lastUpdateTime,
            installerPackageName = installerPkg,
            canLaunch = canLaunch,
            iconBitmap = iconBitmap
        )
    }

    fun scanAllInstalledCekayPackages(context: Context): List<InstalledPackageInfo> {
        val pm = context.packageManager
        val installedList = try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.getInstalledPackages(PackageManager.PackageInfoFlags.of(0L))
            } else {
                @Suppress("DEPRECATION")
                pm.getInstalledPackages(0)
            }
        } catch (_: Throwable) {
            emptyList()
        }

        return installedList
            .mapNotNull { it.packageName }
            .filter { it.startsWith("de.cekay.", ignoreCase = true) }
            .mapNotNull { inspectInstalledPackage(context, it) }
    }

    fun inspectDownloadedApkArchive(context: Context, apkFile: File): ApkArchiveMetadata {
        if (!apkFile.exists() || apkFile.length() == 0L) {
            throw IllegalStateException("Heruntergeladene APK-Datei existiert nicht oder ist leer.")
        }
        val pm = context.packageManager
        val flags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            PackageManager.GET_SIGNING_CERTIFICATES
        } else {
            @Suppress("DEPRECATION")
            PackageManager.GET_SIGNATURES
        }

        val archiveInfo = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            pm.getPackageArchiveInfo(
                apkFile.absolutePath,
                PackageManager.PackageInfoFlags.of(flags.toLong())
            )
        } else {
            @Suppress("DEPRECATION")
            pm.getPackageArchiveInfo(apkFile.absolutePath, flags)
        } ?: throw IllegalStateException("APK-Archiv ist beschädigt oder kein gültiges Android-Paket.")

        archiveInfo.applicationInfo?.apply {
            sourceDir = apkFile.absolutePath
            publicSourceDir = apkFile.absolutePath
        }

        val appLabel = try {
            archiveInfo.applicationInfo?.loadLabel(pm)?.toString()?.trim()?.takeIf { it.isNotBlank() }
        } catch (_: Throwable) {
            null
        }

        return ApkArchiveMetadata(
            packageName = archiveInfo.packageName,
            versionCode = PackageInfoCompat.getLongVersionCode(archiveInfo),
            versionName = archiveInfo.versionName?.takeIf { it.isNotBlank() } ?: "?",
            appLabel = appLabel,
            certSha256 = extractSigningCertSha256(archiveInfo),
            fileSizeBytes = apkFile.length()
        )
    }

    @Suppress("DEPRECATION")
    private fun getPackageInfoCompat(pm: PackageManager, packageName: String): PackageInfo {
        val flags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            PackageManager.GET_SIGNING_CERTIFICATES
        } else {
            PackageManager.GET_SIGNATURES
        }
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            pm.getPackageInfo(packageName, PackageManager.PackageInfoFlags.of(flags.toLong()))
        } else {
            pm.getPackageInfo(packageName, flags)
        }
    }

    @Suppress("DEPRECATION")
    private fun extractSigningCertSha256(pkgInfo: PackageInfo): String? {
        return try {
            val certBytes: ByteArray? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                val signingInfo = pkgInfo.signingInfo
                val sigs = if (signingInfo == null) {
                    null
                } else if (signingInfo.hasMultipleSigners()) {
                    signingInfo.apkContentsSigners
                } else {
                    signingInfo.signingCertificateHistory
                }
                sigs?.firstOrNull()?.toByteArray()
            } else {
                pkgInfo.signatures?.firstOrNull()?.toByteArray()
            }
            certBytes?.let { sha256Hex(it) }
        } catch (_: Throwable) {
            null
        }
    }

    internal fun sha256Hex(bytes: ByteArray): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(bytes)
        return digest.joinToString("") { b -> "%02x".format(Locale.ROOT, b) }
    }

    private fun resolveInstallerPackageName(pm: PackageManager, packageName: String): String? {
        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                pm.getInstallSourceInfo(packageName).installingPackageName
            } else {
                @Suppress("DEPRECATION")
                pm.getInstallerPackageName(packageName)
            }
        } catch (_: Throwable) {
            null
        }
    }

    private fun drawableToImageBitmap(drawable: Drawable, targetPx: Int = 128): ImageBitmap {
        if (drawable is BitmapDrawable && drawable.bitmap != null) {
            return drawable.bitmap.asImageBitmap()
        }
        val width = drawable.intrinsicWidth.takeIf { it in 1..256 } ?: targetPx
        val height = drawable.intrinsicHeight.takeIf { it in 1..256 } ?: targetPx
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        drawable.setBounds(0, 0, canvas.width, canvas.height)
        drawable.draw(canvas)
        return bitmap.asImageBitmap()
    }
}
