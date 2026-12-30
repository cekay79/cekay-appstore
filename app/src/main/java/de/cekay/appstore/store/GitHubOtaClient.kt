package de.cekay.appstore.store

import android.content.Context
import de.cekay.appstore.model.BuiltInCatalog
import de.cekay.appstore.model.CatalogAppEntry
import de.cekay.appstore.model.DiscoveredGitHubApp
import de.cekay.appstore.model.RemoteOtaManifest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import kotlin.coroutines.coroutineContext

object GitHubOtaClient {

    private const val USER_AGENT = "CeKay-AppStore-Android/1.0"
    private val VERSION_CODE_REGEX = Regex("""(?:#|versionCode\s*=\s*)(\d+)""", RegexOption.IGNORE_CASE)
    private val VERSION_NAME_REGEX = Regex("""v(\d+\.\d+\.\d+[A-Za-z0-9._-]*)""")
    private val APPLICATION_ID_REGEX = Regex("""applicationId\s*=\s*"([^"]+)"""")
    private val APP_NAME_XML_REGEX = Regex("""<string\s+name="app_name"[^>]*>([^<]+)</string>""")

    fun parseManifestOrReleaseJson(
        rawJson: String,
        defaultApkName: String = "update.apk",
        fetchedVia: String = "github-ota"
    ): RemoteOtaManifest {
        val root = JSONObject(rawJson)

        if (root.has("apkDownloadUrl")) {
            val remoteVc = if (root.has("versionCode") && !root.isNull("versionCode")) {
                root.optLong("versionCode").takeIf { it > 0L }
            } else {
                null
            }
            val remoteVn = root.optString("versionName").trim().takeIf { it.isNotBlank() }
            val title = root.optString("title").trim().ifBlank {
                "Build #${remoteVc ?: "?"} (v${remoteVn ?: "?"})"
            }
            val downloadUrl = root.optString("apkDownloadUrl").trim()
            if (downloadUrl.isBlank()) {
                throw IllegalStateException("apkDownloadUrl fehlt in ota-manifest.json.")
            }
            val manifestPkg = root.optString("packageName").trim()
                .ifBlank { root.optString("applicationId").trim() }
                .takeIf { it.isNotBlank() }

            return RemoteOtaManifest(
                versionCode = remoteVc,
                versionName = remoteVn,
                title = title,
                notes = root.optString("notes", "").trim(),
                apkDownloadUrl = downloadUrl,
                apkFileName = root.optString("apkFileName", defaultApkName).ifBlank { defaultApkName },
                apkSizeBytes = root.optLong("apkSizeBytes", 0L),
                publishedAt = root.optString("publishedAt", "").trim(),
                manifestPackageName = manifestPkg,
                fetchedVia = fetchedVia,
                checkedAtMs = System.currentTimeMillis()
            )
        }

        // Fallback: GitHub Releases API JSON format
        val title = root.optString("name").trim().ifBlank { root.optString("tag_name", "ota") }
        val body = root.optString("body", "").trim()
        val publishedAt = root.optString("published_at", "").trim()
        val assets = root.optJSONArray("assets")
            ?: throw IllegalStateException("GitHub Release enthält keine Assets.")

        var apkAsset: JSONObject? = null
        for (i in 0 until assets.length()) {
            val candidate = assets.getJSONObject(i)
            if (candidate.optString("name").endsWith(".apk", ignoreCase = true)) {
                apkAsset = candidate
                break
            }
        }
        val resolvedAsset = apkAsset
            ?: throw IllegalStateException("Keine .apk-Datei im GitHub Release '$title' gefunden.")

        val combinedText = "$title\n$body\n${resolvedAsset.optString("name")}"
        val remoteVersionCode = VERSION_CODE_REGEX.find(combinedText)
            ?.groupValues
            ?.getOrNull(1)
            ?.toLongOrNull()

        val remoteVersionName = VERSION_NAME_REGEX.find(combinedText)
            ?.groupValues
            ?.getOrNull(1)

        val downloadUrl = resolvedAsset.optString("browser_download_url").trim()
        if (downloadUrl.isBlank()) {
            throw IllegalStateException("APK-Download-URL fehlt im GitHub Release.")
        }

        return RemoteOtaManifest(
            versionCode = remoteVersionCode,
            versionName = remoteVersionName,
            title = title,
            notes = body,
            apkDownloadUrl = downloadUrl,
            apkFileName = resolvedAsset.optString("name", defaultApkName).ifBlank { defaultApkName },
            apkSizeBytes = resolvedAsset.optLong("size", 0L),
            publishedAt = resolvedAsset.optString("updated_at").ifBlank { publishedAt },
            manifestPackageName = null,
            fetchedVia = fetchedVia,
            checkedAtMs = System.currentTimeMillis()
        )
    }

    suspend fun fetchAppManifest(
        entry: CatalogAppEntry,
        storage: LocalStoreStorage? = null,
        githubToken: String? = null
    ): RemoteOtaManifest = withContext(Dispatchers.IO) {
        val repo = entry.githubRepo.trim()
        val branch = entry.otaBranch.trim().ifBlank { "ota" }
        val slug = repo.substringAfterLast('/')
        val defaultApk = "$slug.apk"

        val contentsUrl = "https://api.github.com/repos/$repo/contents/ota-manifest.json?ref=$branch"
        val rawFallbackUrl =
            "https://raw.githubusercontent.com/$repo/$branch/ota-manifest.json?cb=${System.currentTimeMillis()}"

        // 1. Primary: GitHub Contents API with ETag (0s lag, 304 Not Modified costs 0 rate-limit quota)
        try {
            val (body, source) = httpGetWithEtag(
                url = contentsUrl,
                acceptHeader = "application/vnd.github.raw+json",
                storage = storage,
                githubToken = githubToken,
                sourceName = "github-api"
            )
            return@withContext parseManifestOrReleaseJson(body, defaultApk, source)
        } catch (_: Throwable) {
            // Fall through to raw.githubusercontent.com CDN
        }

        // 2. Secondary: raw.githubusercontent.com (no 60 req/hr API limit)
        try {
            val rawBody = httpGetDirect(
                url = rawFallbackUrl,
                acceptHeader = "application/json",
                githubToken = githubToken
            )
            return@withContext parseManifestOrReleaseJson(rawBody, defaultApk, "github-raw")
        } catch (rawErr: Throwable) {
            // 3. Tertiary: GitHub Release tag fallback (e.g. ota-latest or latest)
            val fallbackTag = entry.fallbackReleaseTag
            val releaseUrls = buildList {
                if (!fallbackTag.isNullOrBlank()) {
                    add("https://api.github.com/repos/$repo/releases/tags/$fallbackTag")
                }
                add("https://api.github.com/repos/$repo/releases/latest")
            }
            for (relUrl in releaseUrls) {
                try {
                    val (relBody, relSource) = httpGetWithEtag(
                        url = relUrl,
                        acceptHeader = "application/vnd.github+json",
                        storage = storage,
                        githubToken = githubToken,
                        sourceName = "github-release"
                    )
                    return@withContext parseManifestOrReleaseJson(relBody, defaultApk, relSource)
                } catch (_: Throwable) {
                }
            }
            throw rawErr
        }
    }

    suspend fun discoverCekayAndroidRepos(
        owner: String,
        knownReposLower: Set<String>,
        storage: LocalStoreStorage? = null,
        githubToken: String? = null
    ): List<DiscoveredGitHubApp> = withContext(Dispatchers.IO) {
        val listUrl = "https://api.github.com/users/${owner.trim()}/repos?per_page=60&sort=pushed"
        val (reposJson, _) = httpGetWithEtag(
            url = listUrl,
            acceptHeader = "application/vnd.github+json",
            storage = storage,
            githubToken = githubToken,
            sourceName = "github-discovery"
        )
        val arr = JSONArray(reposJson)
        data class CandidateRepo(
            val fullName: String,
            val name: String,
            val description: String,
            val pushedAt: String
        )

        val candidates = mutableListOf<CandidateRepo>()
        for (i in 0 until arr.length()) {
            val obj = arr.getJSONObject(i)
            if (obj.optBoolean("fork", false) || obj.optBoolean("archived", false)) continue
            val fullName = obj.optString("full_name").trim()
            if (fullName.isBlank()) continue
            if (fullName.lowercase() in knownReposLower) continue
            candidates.add(
                CandidateRepo(
                    fullName = fullName,
                    name = obj.optString("name", fullName.substringAfterLast('/')),
                    description = obj.optString("description", "").trim(),
                    pushedAt = obj.optString("pushed_at", "")
                )
            )
            if (candidates.size >= 25) break
        }

        coroutineScope {
            candidates.map { candidate ->
                async {
                    probeCandidateAndroidRepo(
                        fullName = candidate.fullName,
                        repoName = candidate.name,
                        description = candidate.description,
                        pushedAt = candidate.pushedAt,
                        githubToken = githubToken
                    )
                }
            }.awaitAll().filterNotNull()
        }
    }

    suspend fun probeSingleRepoMetadata(
        githubRepo: String,
        otaBranch: String = "ota",
        githubToken: String? = null
    ): Pair<RemoteOtaManifest?, Pair<String?, String?>> = withContext(Dispatchers.IO) {
        val cleanRepo = githubRepo.trim().removePrefix("https://github.com/").trim('/')
        val slug = cleanRepo.substringAfterLast('/')
        val tempEntry = CatalogAppEntry(
            id = CatalogAppEntry.slugifyRepo(cleanRepo),
            displayName = slug,
            subtitle = "",
            description = "",
            packageName = "",
            githubRepo = cleanRepo,
            otaBranch = otaBranch
        )
        val manifest = try {
            fetchAppManifest(tempEntry, storage = null, githubToken = githubToken)
        } catch (_: Throwable) {
            null
        }
        val gradlePkg = manifest?.manifestPackageName ?: detectApplicationIdFromMain(cleanRepo, githubToken)
        val xmlAppName = detectAppNameFromStringsXml(cleanRepo, githubToken)
        manifest to (gradlePkg to xmlAppName)
    }

    private fun probeCandidateAndroidRepo(
        fullName: String,
        repoName: String,
        description: String,
        pushedAt: String,
        githubToken: String?
    ): DiscoveredGitHubApp? {
        val rawManifestUrl =
            "https://raw.githubusercontent.com/$fullName/ota/ota-manifest.json?cb=${System.currentTimeMillis()}"
        val manifestJson = try {
            httpGetDirect(rawManifestUrl, "application/json", githubToken, timeoutMs = 6_000)
        } catch (_: Throwable) {
            return null
        }
        val manifest = try {
            parseManifestOrReleaseJson(manifestJson, "$repoName.apk", "github-raw")
        } catch (_: Throwable) {
            return null
        }

        val builtIn = BuiltInCatalog.findByRepo(fullName)
        val detectedPkg = manifest.manifestPackageName
            ?: builtIn?.packageName
            ?: detectApplicationIdFromMain(fullName, githubToken)
            ?: ""

        val detectedName = builtIn?.displayName
            ?: detectAppNameFromStringsXml(fullName, githubToken)
            ?: repoName

        return DiscoveredGitHubApp(
            repoFullName = fullName,
            repoName = repoName,
            description = description,
            detectedPackageName = detectedPkg,
            detectedDisplayName = detectedName,
            manifest = manifest,
            pushedAt = pushedAt
        )
    }

    internal fun extractApplicationIdFromGradle(gradleText: String): String? {
        return APPLICATION_ID_REGEX.find(gradleText)?.groupValues?.getOrNull(1)?.trim()
            ?.takeIf { it.isNotBlank() }
    }

    internal fun extractAppNameFromStringsXml(xmlText: String): String? {
        return APP_NAME_XML_REGEX.find(xmlText)?.groupValues?.getOrNull(1)?.trim()
            ?.replace("&amp;", "&")
            ?.takeIf { it.isNotBlank() }
    }

    private fun detectApplicationIdFromMain(fullName: String, githubToken: String?): String? {
        val url = "https://raw.githubusercontent.com/$fullName/main/app/build.gradle.kts"
        return try {
            val text = httpGetDirect(url, "text/plain", githubToken, timeoutMs = 5_000)
            extractApplicationIdFromGradle(text)
        } catch (_: Throwable) {
            null
        }
    }

    private fun detectAppNameFromStringsXml(fullName: String, githubToken: String?): String? {
        val url = "https://raw.githubusercontent.com/$fullName/main/app/src/main/res/values/strings.xml"
        return try {
            val text = httpGetDirect(url, "text/plain", githubToken, timeoutMs = 5_000)
            extractAppNameFromStringsXml(text)
        } catch (_: Throwable) {
            null
        }
    }

    private fun httpGetWithEtag(
        url: String,
        acceptHeader: String,
        storage: LocalStoreStorage?,
        githubToken: String?,
        sourceName: String
    ): Pair<String, String> {
        val cachedEtag = storage?.getHttpEtag(url)
        val cachedBody = storage?.getHttpCachedBody(url)

        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 9_000
            readTimeout = 9_000
            useCaches = false
            setRequestProperty("Accept", acceptHeader)
            setRequestProperty("Cache-Control", "no-cache")
            setRequestProperty("User-Agent", USER_AGENT)
            if (!githubToken.isNullOrBlank()) {
                setRequestProperty("Authorization", "Bearer ${githubToken.trim()}")
            }
            if (!cachedEtag.isNullOrBlank() && !cachedBody.isNullOrBlank()) {
                setRequestProperty("If-None-Match", cachedEtag)
            }
        }
        try {
            val code = conn.responseCode
            if (code == HttpURLConnection.HTTP_NOT_MODIFIED && !cachedBody.isNullOrBlank()) {
                return cachedBody to "$sourceName (304 ETag)"
            }
            if (code == HttpURLConnection.HTTP_NOT_FOUND) {
                throw IllegalStateException("OTA-Manifest auf GitHub nicht gefunden (404).")
            }
            if (code !in 200..299) {
                val err = conn.errorStream?.bufferedReader()?.use { it.readText() } ?: ""
                throw IllegalStateException("GitHub HTTP $code: ${err.take(160)}")
            }
            val body = conn.inputStream.bufferedReader().use { it.readText() }
            val newEtag = conn.getHeaderField("ETag")
            storage?.saveHttpEtagResponse(url, newEtag, body)
            return body to sourceName
        } finally {
            conn.disconnect()
        }
    }

    private fun httpGetDirect(
        url: String,
        acceptHeader: String,
        githubToken: String?,
        timeoutMs: Int = 9_000
    ): String {
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = timeoutMs
            readTimeout = timeoutMs
            useCaches = false
            setRequestProperty("Accept", acceptHeader)
            setRequestProperty("Cache-Control", "no-cache")
            setRequestProperty("User-Agent", USER_AGENT)
            if (!githubToken.isNullOrBlank() && url.contains("api.github.com")) {
                setRequestProperty("Authorization", "Bearer ${githubToken.trim()}")
            }
        }
        try {
            val code = conn.responseCode
            if (code == HttpURLConnection.HTTP_NOT_FOUND) {
                throw IllegalStateException("OTA-Manifest noch nicht veröffentlicht (404).")
            }
            if (code !in 200..299) {
                val err = conn.errorStream?.bufferedReader()?.use { it.readText() } ?: ""
                throw IllegalStateException("HTTP $code: ${err.take(160)}")
            }
            return conn.inputStream.bufferedReader().use { it.readText() }
        } finally {
            conn.disconnect()
        }
    }

    suspend fun downloadApkToCache(
        context: Context,
        appId: String,
        versionCode: Long?,
        downloadUrl: String,
        expectedBytes: Long = 0L,
        githubToken: String? = null,
        onProgress: (percent: Int, downloadedBytes: Long, totalBytes: Long) -> Unit = { _, _, _ -> }
    ): File = withContext(Dispatchers.IO) {
        val otaDir = getOtaCacheDir(context)
        val safeSlug = appId.replace(Regex("[^a-zA-Z0-9._-]"), "-")
        val vcSuffix = versionCode?.let { "-v$it" } ?: "-latest"
        val finalFile = File(otaDir, "$safeSlug$vcSuffix.apk")
        val partFile = File(otaDir, "$safeSlug$vcSuffix.apk.part")

        var currentUrl = downloadUrl
        var redirects = 0
        while (redirects < 8) {
            coroutineContext.ensureActive()
            val conn = (URL(currentUrl).openConnection() as HttpURLConnection).apply {
                instanceFollowRedirects = false
                connectTimeout = 15_000
                readTimeout = 45_000
                setRequestProperty("User-Agent", USER_AGENT)
                if (!githubToken.isNullOrBlank() &&
                    (currentUrl.contains("api.github.com") || currentUrl.contains("github.com/"))
                ) {
                    setRequestProperty("Authorization", "Bearer ${githubToken.trim()}")
                }
            }
            val code = conn.responseCode
            if (code in 300..399) {
                val location = conn.getHeaderField("Location")
                conn.disconnect()
                if (location.isNullOrBlank()) {
                    throw IllegalStateException("Redirect ohne Ziel-URL beim APK-Download.")
                }
                currentUrl = URL(URL(currentUrl), location).toString()
                redirects++
                continue
            }
            try {
                if (code !in 200..299) {
                    throw IllegalStateException("APK-Download fehlgeschlagen (HTTP $code).")
                }
                val totalBytes = conn.contentLengthLong.takeIf { it > 0L } ?: expectedBytes
                conn.inputStream.use { input ->
                    FileOutputStream(partFile).use { output ->
                        val buffer = ByteArray(32 * 1024)
                        var downloaded = 0L
                        var lastReportedPct = -1
                        var read: Int
                        while (input.read(buffer).also { read = it } != -1) {
                            coroutineContext.ensureActive()
                            output.write(buffer, 0, read)
                            downloaded += read
                            val pct = if (totalBytes > 0L) {
                                ((downloaded * 100L) / totalBytes).toInt().coerceIn(0, 99)
                            } else {
                                50
                            }
                            if (pct != lastReportedPct) {
                                lastReportedPct = pct
                                onProgress(pct, downloaded, totalBytes)
                            }
                        }
                        output.flush()
                    }
                }
                if (partFile.length() < 10_000L) {
                    partFile.delete()
                    throw IllegalStateException("Heruntergeladene APK ist ungültig oder leer (${partFile.length()} Bytes).")
                }
                if (finalFile.exists()) {
                    finalFile.delete()
                }
                if (!partFile.renameTo(finalFile)) {
                    partFile.copyTo(finalFile, overwrite = true)
                    partFile.delete()
                }
                onProgress(100, finalFile.length(), finalFile.length())
                return@withContext finalFile
            } finally {
                conn.disconnect()
            }
        }
        throw IllegalStateException("Zu viele Redirects beim APK-Download.")
    }

    fun getOtaCacheDir(context: Context): File {
        return File(context.cacheDir, "ota").apply {
            if (!exists()) mkdirs()
        }
    }

    fun listCachedApkFiles(context: Context): List<File> {
        val dir = getOtaCacheDir(context)
        return dir.listFiles()
            ?.filter { it.isFile && (it.name.endsWith(".apk") || it.name.endsWith(".part")) }
            ?.sortedByDescending { it.lastModified() }
            .orEmpty()
    }

    fun clearApkCache(context: Context): Long {
        var freed = 0L
        for (file in listCachedApkFiles(context)) {
            val len = file.length()
            if (file.delete()) {
                freed += len
            }
        }
        return freed
    }
}
