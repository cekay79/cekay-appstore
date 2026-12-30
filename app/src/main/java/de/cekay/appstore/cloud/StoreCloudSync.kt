package de.cekay.appstore.cloud

import android.content.Context
import android.os.Build
import android.provider.Settings
import com.google.firebase.FirebaseApp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.Query
import de.cekay.appstore.BuildConfig
import de.cekay.appstore.logging.LogLevel
import de.cekay.appstore.logging.RemoteDebugLogger
import de.cekay.appstore.model.AppCategory
import de.cekay.appstore.model.CatalogAppEntry
import de.cekay.appstore.model.InstallActionType
import de.cekay.appstore.model.InstallHistoryRecord
import de.cekay.appstore.model.StoreAppItemState
import kotlinx.coroutines.tasks.await
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale

data class CloudDeviceSnapshot(
    val deviceId: String,
    val deviceModel: String,
    val androidSdk: Int,
    val storeVersionName: String,
    val storeVersionCode: Int,
    val installedCount: Int,
    val updatesAvailableCount: Int
)

object StoreCloudSync {

    private fun db(): FirebaseFirestore {
        return FirebaseFirestore.getInstance(FirebaseApp.getInstance(), BuildConfig.FIRESTORE_DB_ID)
    }

    fun resolveStableDeviceKey(context: Context): String {
        val rawAndroidId = try {
            Settings.Secure.getString(context.contentResolver, Settings.Secure.ANDROID_ID)
        } catch (_: Throwable) {
            null
        }
        val cleanId = rawAndroidId?.trim()?.lowercase(Locale.ROOT)
            ?.replace(Regex("[^a-z0-9_-]"), "")
            ?.take(64)
        val modelSlug = RemoteDebugLogger.deviceModelString()
            .lowercase(Locale.ROOT)
            .replace(Regex("[^a-z0-9]+"), "-")
            .trim('-')
            .take(48)
            .ifBlank { "android" }
        return if (!cleanId.isNullOrBlank()) {
            "$modelSlug-${cleanId.take(16)}".take(128)
        } else {
            modelSlug.take(128)
        }
    }

    suspend fun upsertCustomRepo(entry: CatalogAppEntry): Boolean {
        val user = FirebaseAuth.getInstance().currentUser ?: return false
        val slug = entry.id.trim().take(128).ifBlank { return false }
        return try {
            val docRef = db()
                .collection("users")
                .document(user.uid)
                .collection("custom_repos")
                .document(slug)

            val existing = docRef.get().await()
            val mutablePayload = mutableMapOf<String, Any>(
                "displayName" to entry.displayName.ifBlank { slug }.take(100),
                "subtitle" to entry.subtitle.take(200),
                "description" to entry.description.take(1500),
                "packageName" to entry.packageName.ifBlank { "de.cekay.custom" }.take(160),
                "githubRepo" to entry.githubRepo.take(160),
                "otaBranch" to entry.otaBranch.ifBlank { "ota" }.take(80),
                "category" to entry.category.name,
                "accentHex" to CatalogAppEntry.normalizeHexColor(entry.accentHex),
                "pinned" to entry.pinned,
                "updatedAt" to FieldValue.serverTimestamp()
            )

            if (existing.exists()) {
                docRef.update(mutablePayload).await()
            } else {
                mutablePayload["ownerId"] = user.uid.take(128)
                mutablePayload["appId"] = slug
                mutablePayload["createdAt"] = FieldValue.serverTimestamp()
                docRef.set(mutablePayload).await()
            }
            true
        } catch (t: Throwable) {
            RemoteDebugLogger.log(
                LogLevel.WARN,
                "CloudSync",
                "Konnte Custom-Repo '$slug' nicht in Firestore speichern: ${t.message}"
            )
            false
        }
    }

    suspend fun deleteCustomRepo(repoId: String): Boolean {
        val user = FirebaseAuth.getInstance().currentUser ?: return false
        val slug = repoId.trim().take(128).ifBlank { return false }
        return try {
            db()
                .collection("users")
                .document(user.uid)
                .collection("custom_repos")
                .document(slug)
                .delete()
                .await()
            true
        } catch (t: Throwable) {
            RemoteDebugLogger.log(
                LogLevel.WARN,
                "CloudSync",
                "Konnte Custom-Repo '$slug' nicht aus Firestore löschen: ${t.message}"
            )
            false
        }
    }

    suspend fun fetchCloudCustomRepos(user: FirebaseUser): List<CatalogAppEntry> {
        return try {
            val snap = db()
                .collection("users")
                .document(user.uid)
                .collection("custom_repos")
                .orderBy("updatedAt", Query.Direction.DESCENDING)
                .limit(50)
                .get()
                .await()

            snap.documents.mapNotNull { doc ->
                val repo = doc.getString("githubRepo")?.trim().orEmpty()
                val pkg = doc.getString("packageName")?.trim().orEmpty()
                if (repo.length < 3 || pkg.isBlank()) return@mapNotNull null
                CatalogAppEntry(
                    id = doc.getString("appId")?.trim().orEmpty().ifBlank { doc.id },
                    displayName = doc.getString("displayName")?.trim().orEmpty().ifBlank { repo },
                    subtitle = doc.getString("subtitle").orEmpty(),
                    description = doc.getString("description").orEmpty(),
                    packageName = pkg,
                    githubRepo = repo,
                    otaBranch = doc.getString("otaBranch")?.trim().orEmpty().ifBlank { "ota" },
                    category = AppCategory.fromRaw(doc.getString("category")),
                    accentHex = CatalogAppEntry.normalizeHexColor(doc.getString("accentHex") ?: "#2979FF"),
                    isBuiltIn = false,
                    isSelfStore = false,
                    pinned = doc.getBoolean("pinned") ?: false
                )
            }
        } catch (t: Throwable) {
            RemoteDebugLogger.log(
                LogLevel.WARN,
                "CloudSync",
                "Custom-Repos konnten nicht geladen werden: ${t.message}"
            )
            emptyList()
        }
    }

    suspend fun pushInstallHistoryEvent(record: InstallHistoryRecord): Boolean {
        val user = FirebaseAuth.getInstance().currentUser ?: return false
        val docId = record.id.trim().take(128).ifBlank { return false }
        return try {
            val payload = mutableMapOf<String, Any>(
                "ownerId" to user.uid.take(128),
                "appId" to record.appId.ifBlank { "app" }.take(128),
                "appName" to record.appName.ifBlank { "CeKay App" }.take(100),
                "packageName" to record.packageName.ifBlank { "de.cekay.unknown" }.take(160),
                "action" to record.action.name,
                "toVersionName" to record.toVersionName.ifBlank { "1.0.0" }.take(40),
                "toVersionCode" to record.toVersionCode.coerceIn(1L, 10_000_000L),
                "deviceModel" to RemoteDebugLogger.deviceModelString(),
                "createdAt" to FieldValue.serverTimestamp()
            )
            if (!record.fromVersionName.isNullOrBlank()) {
                payload["fromVersionName"] = record.fromVersionName.take(40)
            }
            if (record.fromVersionCode != null && record.fromVersionCode >= 0L) {
                payload["fromVersionCode"] = record.fromVersionCode.coerceIn(0L, 10_000_000L)
            }

            db()
                .collection("users")
                .document(user.uid)
                .collection("install_history")
                .document(docId)
                .set(payload)
                .await()
            true
        } catch (t: Throwable) {
            RemoteDebugLogger.log(
                LogLevel.WARN,
                "CloudSync",
                "Installations-Event konnte nicht synchronisiert werden: ${t.message}"
            )
            false
        }
    }

    suspend fun fetchCloudInstallHistory(user: FirebaseUser): List<InstallHistoryRecord> {
        return try {
            val snap = db()
                .collection("users")
                .document(user.uid)
                .collection("install_history")
                .orderBy("createdAt", Query.Direction.DESCENDING)
                .limit(50)
                .get()
                .await()

            snap.documents.mapNotNull { doc ->
                val rawAction = doc.getString("action") ?: "UPDATE"
                val action = InstallActionType.entries.firstOrNull {
                    it.name.equals(rawAction, ignoreCase = true)
                } ?: InstallActionType.UPDATE
                val ts = doc.getTimestamp("createdAt")?.toDate()?.time ?: System.currentTimeMillis()
                InstallHistoryRecord(
                    id = doc.id,
                    appId = doc.getString("appId").orEmpty(),
                    appName = doc.getString("appName").orEmpty(),
                    packageName = doc.getString("packageName").orEmpty(),
                    action = action,
                    fromVersionName = doc.getString("fromVersionName"),
                    fromVersionCode = doc.getLong("fromVersionCode"),
                    toVersionName = doc.getString("toVersionName") ?: "?",
                    toVersionCode = (doc.getLong("toVersionCode") ?: 1L).coerceAtLeast(1L),
                    timestampMs = ts,
                    syncedToCloud = true
                )
            }
        } catch (t: Throwable) {
            RemoteDebugLogger.log(
                LogLevel.WARN,
                "CloudSync",
                "Cloud-Installationsverlauf konnte nicht geladen werden: ${t.message}"
            )
            emptyList()
        }
    }

    suspend fun syncDeviceInventorySnapshot(
        context: Context,
        items: List<StoreAppItemState>
    ): Boolean {
        val user = FirebaseAuth.getInstance().currentUser ?: return false
        val deviceKey = resolveStableDeviceKey(context)
        return try {
            val summaryArr = JSONArray()
            for (item in items) {
                val obj = JSONObject().apply {
                    put("id", item.entry.id)
                    put("pkg", item.effectivePackageName)
                    put("installedVc", item.installed?.versionCode ?: 0L)
                    put("installedVn", item.installed?.versionName ?: "")
                    put("remoteVc", item.remote?.versionCode ?: 0L)
                    put("remoteVn", item.remote?.versionName ?: "")
                    put("status", item.status.name)
                }
                summaryArr.put(obj)
            }
            val summaryJson = summaryArr.toString().take(20000).ifBlank { "[]" }
            val installedCount = items.count { it.isInstalled }.coerceIn(0, 200)
            val updatesCount = items.count { it.isUpdateAvailable }.coerceIn(0, 200)

            val payload = mapOf(
                "ownerId" to user.uid.take(128),
                "deviceId" to deviceKey,
                "deviceModel" to RemoteDebugLogger.deviceModelString(),
                "androidSdk" to Build.VERSION.SDK_INT.coerceIn(21, 100),
                "storeVersionName" to BuildConfig.VERSION_NAME.ifBlank { "1.0.0" }.take(32),
                "storeVersionCode" to BuildConfig.VERSION_CODE.coerceIn(1, 1_000_000),
                "installedCount" to installedCount,
                "updatesAvailableCount" to updatesCount,
                "summaryJson" to summaryJson,
                "updatedAt" to FieldValue.serverTimestamp()
            )

            db()
                .collection("users")
                .document(user.uid)
                .collection("device_inventory")
                .document(deviceKey)
                .set(payload)
                .await()
            true
        } catch (t: Throwable) {
            RemoteDebugLogger.log(
                LogLevel.WARN,
                "CloudSync",
                "Geräte-Inventar konnte nicht synchronisiert werden: ${t.message}"
            )
            false
        }
    }

    suspend fun fetchSyncedDevices(user: FirebaseUser): List<CloudDeviceSnapshot> {
        return try {
            val snap = db()
                .collection("users")
                .document(user.uid)
                .collection("device_inventory")
                .limit(20)
                .get()
                .await()

            snap.documents.map { doc ->
                CloudDeviceSnapshot(
                    deviceId = doc.getString("deviceId") ?: doc.id,
                    deviceModel = doc.getString("deviceModel") ?: "Android",
                    androidSdk = (doc.getLong("androidSdk") ?: 34L).toInt(),
                    storeVersionName = doc.getString("storeVersionName") ?: "1.0.0",
                    storeVersionCode = (doc.getLong("storeVersionCode") ?: 1L).toInt(),
                    installedCount = (doc.getLong("installedCount") ?: 0L).toInt(),
                    updatesAvailableCount = (doc.getLong("updatesAvailableCount") ?: 0L).toInt()
                )
            }
        } catch (_: Throwable) {
            emptyList()
        }
    }
}
