package de.cekay.appstore.store

import android.content.Context
import de.cekay.appstore.model.CatalogAppEntry
import de.cekay.appstore.model.InstallHistoryRecord
import de.cekay.appstore.model.RemoteOtaManifest
import org.json.JSONArray
import org.json.JSONObject

class LocalStoreStorage(context: Context) {

    private val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun loadCustomRepos(): List<CatalogAppEntry> {
        val raw = prefs.getString(KEY_CUSTOM_REPOS, null) ?: return emptyList()
        return try {
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    add(CatalogAppEntry.fromJson(arr.getJSONObject(i)))
                }
            }
        } catch (_: Throwable) {
            emptyList()
        }
    }

    fun saveCustomRepos(entries: List<CatalogAppEntry>) {
        val arr = JSONArray()
        entries.forEach { arr.put(it.toJson()) }
        prefs.edit().putString(KEY_CUSTOM_REPOS, arr.toString()).apply()
    }

    fun loadPinnedBuiltInIds(): Set<String>? {
        if (!prefs.contains(KEY_PINNED_BUILTIN_IDS)) return null
        return prefs.getStringSet(KEY_PINNED_BUILTIN_IDS, emptySet())?.toSet()
    }

    fun savePinnedBuiltInIds(ids: Set<String>) {
        prefs.edit().putStringSet(KEY_PINNED_BUILTIN_IDS, ids).apply()
    }

    fun loadCachedManifests(): Map<String, RemoteOtaManifest> {
        val raw = prefs.getString(KEY_CACHED_MANIFESTS, null) ?: return emptyMap()
        return try {
            val root = JSONObject(raw)
            val result = mutableMapOf<String, RemoteOtaManifest>()
            val keys = root.keys()
            while (keys.hasNext()) {
                val k = keys.next()
                val obj = root.optJSONObject(k) ?: continue
                result[k] = RemoteOtaManifest.fromJson(obj)
            }
            result
        } catch (_: Throwable) {
            emptyMap()
        }
    }

    fun saveCachedManifest(appId: String, manifest: RemoteOtaManifest) {
        val current = loadCachedManifests().toMutableMap()
        current[appId] = manifest
        val root = JSONObject()
        for ((k, v) in current) {
            root.put(k, v.toJson())
        }
        prefs.edit().putString(KEY_CACHED_MANIFESTS, root.toString()).apply()
    }

    fun getHttpEtag(url: String): String? {
        return prefs.getString("etag:$url", null)
    }

    fun getHttpCachedBody(url: String): String? {
        return prefs.getString("body:$url", null)
    }

    fun saveHttpEtagResponse(url: String, etag: String?, body: String) {
        val editor = prefs.edit().putString("body:$url", body)
        if (!etag.isNullOrBlank()) {
            editor.putString("etag:$url", etag)
        }
        editor.apply()
    }

    fun loadInstallHistory(): List<InstallHistoryRecord> {
        val raw = prefs.getString(KEY_INSTALL_HISTORY, null) ?: return emptyList()
        return try {
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    add(InstallHistoryRecord.fromJson(arr.getJSONObject(i)))
                }
            }
        } catch (_: Throwable) {
            emptyList()
        }
    }

    fun saveInstallHistory(records: List<InstallHistoryRecord>) {
        val arr = JSONArray()
        records.take(MAX_HISTORY_ITEMS).forEach { arr.put(it.toJson()) }
        prefs.edit().putString(KEY_INSTALL_HISTORY, arr.toString()).apply()
    }

    fun loadGitHubToken(): String {
        return prefs.getString(KEY_GITHUB_TOKEN, "")?.trim().orEmpty()
    }

    fun saveGitHubToken(token: String) {
        prefs.edit().putString(KEY_GITHUB_TOKEN, token.trim()).apply()
    }

    fun loadLastFullCheckTimeMs(): Long {
        return prefs.getLong(KEY_LAST_CHECK_MS, 0L)
    }

    fun saveLastFullCheckTimeMs(ts: Long) {
        prefs.edit().putLong(KEY_LAST_CHECK_MS, ts).apply()
    }

    companion object {
        private const val PREFS_NAME = "cekay_appstore_storage"
        private const val KEY_CUSTOM_REPOS = "custom_repos_json"
        private const val KEY_PINNED_BUILTIN_IDS = "pinned_builtin_ids"
        private const val KEY_CACHED_MANIFESTS = "cached_manifests_json"
        private const val KEY_INSTALL_HISTORY = "install_history_json"
        private const val KEY_GITHUB_TOKEN = "local_github_pat"
        private const val KEY_LAST_CHECK_MS = "last_full_check_ms"
        private const val MAX_HISTORY_ITEMS = 80
    }
}
