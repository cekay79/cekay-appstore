package de.cekay.appstore.model

import androidx.compose.ui.graphics.ImageBitmap
import org.json.JSONObject
import java.util.Locale
import java.util.UUID

enum class AppCategory(val labelDe: String) {
    SMART_HOME("Smart Home"),
    GAMES("Games"),
    SYSTEM_DEV("System & Dev"),
    TOOLS("Tools");

    companion object {
        fun fromRaw(raw: String?): AppCategory {
            return entries.firstOrNull { it.name.equals(raw, ignoreCase = true) } ?: TOOLS
        }
    }
}

enum class StoreFilter(val labelDe: String) {
    ALL("Alle"),
    UPDATES("Updates"),
    INSTALLED("Installiert"),
    NOT_INSTALLED("Verfügbar"),
    SMART_HOME("Smart Home"),
    GAMES("Games"),
    SYSTEM_DEV("System & Dev")
}

enum class StoreTab(val labelDe: String) {
    CATALOG("Store"),
    UPDATES_HISTORY("Updates"),
    SOURCES("Quellen"),
    CLOUD_DIAGNOSTICS("Cloud & Logs")
}

data class CatalogAppEntry(
    val id: String,
    val displayName: String,
    val subtitle: String,
    val description: String,
    val packageName: String,
    val githubRepo: String,
    val otaBranch: String = "ota",
    val fallbackReleaseTag: String? = null,
    val category: AppCategory = AppCategory.TOOLS,
    val accentHex: String = "#2979FF",
    val isBuiltIn: Boolean = false,
    val isSelfStore: Boolean = false,
    val pinned: Boolean = false
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("id", id)
        put("displayName", displayName)
        put("subtitle", subtitle)
        put("description", description)
        put("packageName", packageName)
        put("githubRepo", githubRepo)
        put("otaBranch", otaBranch)
        if (!fallbackReleaseTag.isNullOrBlank()) {
            put("fallbackReleaseTag", fallbackReleaseTag)
        }
        put("category", category.name)
        put("accentHex", accentHex)
        put("isBuiltIn", isBuiltIn)
        put("isSelfStore", isSelfStore)
        put("pinned", pinned)
    }

    companion object {
        fun fromJson(json: JSONObject): CatalogAppEntry {
            val id = json.optString("id").trim()
            val repo = json.optString("githubRepo").trim()
            return CatalogAppEntry(
                id = id.ifBlank { slugifyRepo(repo) },
                displayName = json.optString("displayName").ifBlank { repo.substringAfterLast('/') },
                subtitle = json.optString("subtitle", ""),
                description = json.optString("description", ""),
                packageName = json.optString("packageName").trim(),
                githubRepo = repo,
                otaBranch = json.optString("otaBranch", "ota").ifBlank { "ota" },
                fallbackReleaseTag = json.optString("fallbackReleaseTag").takeIf { it.isNotBlank() },
                category = AppCategory.fromRaw(json.optString("category")),
                accentHex = normalizeHexColor(json.optString("accentHex", "#2979FF")),
                isBuiltIn = json.optBoolean("isBuiltIn", false),
                isSelfStore = json.optBoolean("isSelfStore", false),
                pinned = json.optBoolean("pinned", false)
            )
        }

        fun slugifyRepo(githubRepo: String): String {
            return githubRepo.trim()
                .lowercase(Locale.ROOT)
                .replace(Regex("[^a-z0-9._-]+"), "-")
                .trim('-')
                .take(120)
                .ifBlank { "custom-app" }
        }

        fun normalizeHexColor(raw: String): String {
            val cleaned = raw.trim()
            return if (cleaned.matches(Regex("^#[0-9A-Fa-f]{6}([0-9A-Fa-f]{2})?$"))) {
                cleaned.uppercase(Locale.ROOT)
            } else {
                "#2979FF"
            }
        }
    }
}

data class InstalledPackageInfo(
    val packageName: String,
    val versionCode: Long,
    val versionName: String,
    val installedLabel: String,
    val certSha256: String?,
    val firstInstallTimeMs: Long,
    val lastUpdateTimeMs: Long,
    val installerPackageName: String?,
    val canLaunch: Boolean,
    val iconBitmap: ImageBitmap? = null
)

data class ApkArchiveMetadata(
    val packageName: String,
    val versionCode: Long,
    val versionName: String,
    val appLabel: String?,
    val certSha256: String?,
    val fileSizeBytes: Long
)

data class RemoteOtaManifest(
    val versionCode: Long?,
    val versionName: String?,
    val title: String,
    val notes: String,
    val apkDownloadUrl: String,
    val apkFileName: String,
    val apkSizeBytes: Long,
    val publishedAt: String,
    val manifestPackageName: String? = null,
    val fetchedVia: String = "github-ota",
    val checkedAtMs: Long = System.currentTimeMillis()
) {
    fun toJson(): JSONObject = JSONObject().apply {
        if (versionCode != null) put("versionCode", versionCode)
        if (!versionName.isNullOrBlank()) put("versionName", versionName)
        put("title", title)
        put("notes", notes)
        put("apkDownloadUrl", apkDownloadUrl)
        put("apkFileName", apkFileName)
        put("apkSizeBytes", apkSizeBytes)
        put("publishedAt", publishedAt)
        if (!manifestPackageName.isNullOrBlank()) put("packageName", manifestPackageName)
        put("fetchedVia", fetchedVia)
        put("checkedAtMs", checkedAtMs)
    }

    companion object {
        fun fromJson(json: JSONObject): RemoteOtaManifest {
            return RemoteOtaManifest(
                versionCode = if (json.has("versionCode")) json.optLong("versionCode") else null,
                versionName = json.optString("versionName").takeIf { it.isNotBlank() },
                title = json.optString("title", "OTA Release"),
                notes = json.optString("notes", ""),
                apkDownloadUrl = json.optString("apkDownloadUrl", ""),
                apkFileName = json.optString("apkFileName", "update.apk"),
                apkSizeBytes = json.optLong("apkSizeBytes", 0L),
                publishedAt = json.optString("publishedAt", ""),
                manifestPackageName = json.optString("packageName").takeIf { it.isNotBlank() },
                fetchedVia = json.optString("fetchedVia", "cache"),
                checkedAtMs = json.optLong("checkedAtMs", 0L)
            )
        }
    }
}

enum class AppUpdateStatus {
    UPDATE_AVAILABLE,
    UP_TO_DATE,
    NOT_INSTALLED,
    INSTALLED_LOCAL_ONLY,
    CHECKING,
    UNAVAILABLE
}

sealed class DownloadInstallPhase {
    data object Idle : DownloadInstallPhase()
    data object Queued : DownloadInstallPhase()
    data class Downloading(
        val progressPercent: Int,
        val downloadedBytes: Long,
        val totalBytes: Long
    ) : DownloadInstallPhase()

    data object Verifying : DownloadInstallPhase()
    data class SignatureConflict(
        val installedSha256: String,
        val apkSha256: String,
        val cachedApkPath: String
    ) : DownloadInstallPhase()

    data class AwaitingUninstallForMigration(
        val cachedApkPath: String
    ) : DownloadInstallPhase()

    data object AwaitingInstallPermission : DownloadInstallPhase()
    data object Installing : DownloadInstallPhase()
    data class Completed(val message: String) : DownloadInstallPhase()
    data class Failed(val error: String) : DownloadInstallPhase()
}

data class StoreAppItemState(
    val entry: CatalogAppEntry,
    val installed: InstalledPackageInfo? = null,
    val remote: RemoteOtaManifest? = null,
    val isCheckingRemote: Boolean = false,
    val remoteError: String? = null,
    val installPhase: DownloadInstallPhase = DownloadInstallPhase.Idle
) {
    val effectivePackageName: String
        get() = entry.packageName.ifBlank { remote?.manifestPackageName.orEmpty() }

    val status: AppUpdateStatus
        get() {
            val inst = installed
            val rem = remote
            return when {
                inst != null && rem?.versionCode != null && rem.versionCode > inst.versionCode ->
                    AppUpdateStatus.UPDATE_AVAILABLE
                inst != null && rem?.versionCode != null && rem.versionCode <= inst.versionCode ->
                    AppUpdateStatus.UP_TO_DATE
                inst != null && rem != null && rem.versionCode == null ->
                    if (!rem.versionName.isNullOrBlank() && rem.versionName != inst.versionName) {
                        AppUpdateStatus.UPDATE_AVAILABLE
                    } else {
                        AppUpdateStatus.UP_TO_DATE
                    }
                inst == null && rem != null && rem.apkDownloadUrl.isNotBlank() ->
                    AppUpdateStatus.NOT_INSTALLED
                inst != null && rem == null ->
                    if (isCheckingRemote) AppUpdateStatus.CHECKING else AppUpdateStatus.INSTALLED_LOCAL_ONLY
                isCheckingRemote ->
                    AppUpdateStatus.CHECKING
                else ->
                    AppUpdateStatus.UNAVAILABLE
            }
        }

    val isUpdateAvailable: Boolean
        get() = status == AppUpdateStatus.UPDATE_AVAILABLE

    val isInstalled: Boolean
        get() = installed != null
}

enum class InstallActionType {
    INSTALL,
    UPDATE,
    REINSTALL,
    CLEAN_REINSTALL
}

data class InstallHistoryRecord(
    val id: String = UUID.randomUUID().toString(),
    val appId: String,
    val appName: String,
    val packageName: String,
    val action: InstallActionType,
    val fromVersionName: String? = null,
    val fromVersionCode: Long? = null,
    val toVersionName: String,
    val toVersionCode: Long,
    val timestampMs: Long = System.currentTimeMillis(),
    val syncedToCloud: Boolean = false
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("id", id)
        put("appId", appId)
        put("appName", appName)
        put("packageName", packageName)
        put("action", action.name)
        if (!fromVersionName.isNullOrBlank()) put("fromVersionName", fromVersionName)
        if (fromVersionCode != null) put("fromVersionCode", fromVersionCode)
        put("toVersionName", toVersionName)
        put("toVersionCode", toVersionCode)
        put("timestampMs", timestampMs)
        put("syncedToCloud", syncedToCloud)
    }

    companion object {
        fun fromJson(json: JSONObject): InstallHistoryRecord {
            val rawAction = json.optString("action", "UPDATE")
            val parsedAction = InstallActionType.entries.firstOrNull {
                it.name.equals(rawAction, ignoreCase = true)
            } ?: InstallActionType.UPDATE
            return InstallHistoryRecord(
                id = json.optString("id").ifBlank { UUID.randomUUID().toString() },
                appId = json.optString("appId", "unknown"),
                appName = json.optString("appName", "App"),
                packageName = json.optString("packageName", ""),
                action = parsedAction,
                fromVersionName = json.optString("fromVersionName").takeIf { it.isNotBlank() },
                fromVersionCode = if (json.has("fromVersionCode")) json.optLong("fromVersionCode") else null,
                toVersionName = json.optString("toVersionName", "?"),
                toVersionCode = json.optLong("toVersionCode", 1L).coerceAtLeast(1L),
                timestampMs = json.optLong("timestampMs", System.currentTimeMillis()),
                syncedToCloud = json.optBoolean("syncedToCloud", false)
            )
        }
    }
}

data class DiscoveredGitHubApp(
    val repoFullName: String,
    val repoName: String,
    val description: String,
    val detectedPackageName: String,
    val detectedDisplayName: String,
    val manifest: RemoteOtaManifest,
    val pushedAt: String
)

fun formatByteSize(bytes: Long): String {
    if (bytes <= 0L) return "—"
    val kb = bytes / 1024.0
    val mb = kb / 1024.0
    return if (mb >= 1.0) {
        String.format(Locale.GERMANY, "%.1f MB", mb)
    } else {
        String.format(Locale.GERMANY, "%.0f KB", kb)
    }
}

fun shortSha256Fingerprint(hex: String?): String {
    if (hex.isNullOrBlank()) return "Unbekannt"
    val clean = hex.replace(":", "").uppercase(Locale.ROOT)
    if (clean.length < 16) return clean
    val grouped = clean.chunked(2).joinToString(":")
    return "${grouped.take(14)}…${grouped.takeLast(11)}"
}
