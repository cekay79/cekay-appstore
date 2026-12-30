package de.cekay.appstore

import de.cekay.appstore.model.AppCategory
import de.cekay.appstore.model.AppUpdateStatus
import de.cekay.appstore.model.CatalogAppEntry
import de.cekay.appstore.model.InstallActionType
import de.cekay.appstore.model.InstallHistoryRecord
import de.cekay.appstore.model.InstalledPackageInfo
import de.cekay.appstore.model.RemoteOtaManifest
import de.cekay.appstore.model.StoreAppItemState
import de.cekay.appstore.model.formatByteSize
import de.cekay.appstore.model.shortSha256Fingerprint
import de.cekay.appstore.store.GitHubOtaClient
import de.cekay.appstore.store.InstalledAppInspector
import de.cekay.appstore.ui.StoreViewModel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class StoreEngineTest {

    @Test
    fun parseOtaManifestJson_parsesStandardCekayOtaBranchManifest() {
        val raw = """
            {
              "versionCode": 13,
              "versionName": "1.8.3",
              "title": "Build #13 (v1.8.3)",
              "notes": "Licht-Rückmeldungen und Thermostat-Diagnose verbessert.",
              "apkFileName": "merten-knx-scanner.apk",
              "apkSizeBytes": 2835541,
              "apkDownloadUrl": "https://github.com/cekay79/merten-knx-scanner/raw/ota/merten-knx-scanner.apk?v=13",
              "publishedAt": "2026-12-29T21:54:21Z"
            }
        """.trimIndent()

        val parsed = GitHubOtaClient.parseManifestOrReleaseJson(raw, "fallback.apk", "github-api")
        assertEquals(13L, parsed.versionCode)
        assertEquals("1.8.3", parsed.versionName)
        assertEquals("Build #13 (v1.8.3)", parsed.title)
        assertEquals("merten-knx-scanner.apk", parsed.apkFileName)
        assertEquals(2835541L, parsed.apkSizeBytes)
        assertTrue(parsed.notes.contains("Thermostat-Diagnose"))
        assertNull(parsed.manifestPackageName)
    }

    @Test
    fun parseOtaManifestJson_extractsOptionalPackageNameWhenPresent() {
        val raw = """
            {
              "packageName": "de.cekay.appstore",
              "versionCode": 1,
              "versionName": "1.0.0",
              "apkDownloadUrl": "https://github.com/cekay79/cekay-appstore/raw/ota/cekay-appstore.apk?v=1"
            }
        """.trimIndent()

        val parsed = GitHubOtaClient.parseManifestOrReleaseJson(raw)
        assertEquals("de.cekay.appstore", parsed.manifestPackageName)
        assertEquals(1L, parsed.versionCode)
        assertEquals("1.0.0", parsed.versionName)
    }

    @Test
    fun parseGitHubReleaseJson_fallsBackCleanlyForHoshiHopperReleaseAssets() {
        val releaseJson = """
            {
              "tag_name": "ota-latest",
              "name": "Build #102 (v0.2.102)",
              "body": "NADIR - Tiefenflug mit der Kestrel durch vier Sektoren",
              "published_at": "2026-12-26T18:54:08Z",
              "assets": [
                {
                  "name": "hoshi-hopper.apk",
                  "size": 8294385,
                  "browser_download_url": "https://github.com/cekay79/hoshi-hopper/releases/download/ota-latest/hoshi-hopper.apk"
                }
              ]
            }
        """.trimIndent()

        val parsed = GitHubOtaClient.parseManifestOrReleaseJson(releaseJson)
        assertEquals(102L, parsed.versionCode)
        assertEquals("0.2.102", parsed.versionName)
        assertEquals("hoshi-hopper.apk", parsed.apkFileName)
        assertEquals(8294385L, parsed.apkSizeBytes)
        assertEquals(
            "https://github.com/cekay79/hoshi-hopper/releases/download/ota-latest/hoshi-hopper.apk",
            parsed.apkDownloadUrl
        )
    }

    @Test
    fun gradleAndStringsXmlExtractors_detectApplicationIdAndAppName() {
        val gradle = """
            android {
                namespace = "de.cekay.mertenknx"
                defaultConfig {
                    applicationId = "de.cekay.mertenknx"
                    versionCode = 13
                }
            }
        """.trimIndent()
        val stringsXml = """
            <?xml version="1.0" encoding="utf-8"?>
            <resources>
                <string name="app_name" translatable="false">Gerstmayr &amp; KNX</string>
            </resources>
        """.trimIndent()

        assertEquals("de.cekay.mertenknx", GitHubOtaClient.extractApplicationIdFromGradle(gradle))
        assertEquals("Gerstmayr & KNX", GitHubOtaClient.extractAppNameFromStringsXml(stringsXml))
    }

    @Test
    fun storeAppItemState_computesUpdateStatusAccurately() {
        val entry = CatalogAppEntry(
            id = "sonos",
            displayName = "Sonos TV LockWidget",
            subtitle = "",
            description = "",
            packageName = "de.cekay.sonostvwidget",
            githubRepo = "cekay79/sonos-tv-lockwidget",
            category = AppCategory.SMART_HOME
        )
        val installedV1 = InstalledPackageInfo(
            packageName = "de.cekay.sonostvwidget",
            versionCode = 1L,
            versionName = "1.0.0",
            installedLabel = "Sonos TV",
            certSha256 = "fe038195",
            firstInstallTimeMs = 1000L,
            lastUpdateTimeMs = 1000L,
            installerPackageName = null,
            canLaunch = true
        )
        val remoteV2 = RemoteOtaManifest(
            versionCode = 2L,
            versionName = "1.1.0",
            title = "Build #2",
            notes = "Neu",
            apkDownloadUrl = "https://example.com/sonos.apk",
            apkFileName = "sonos.apk",
            apkSizeBytes = 2500000L,
            publishedAt = "2026-12-30T20:00:00Z"
        )

        val notInstalled = StoreAppItemState(entry = entry, installed = null, remote = remoteV2)
        assertEquals(AppUpdateStatus.NOT_INSTALLED, notInstalled.status)
        assertFalse(notInstalled.isUpdateAvailable)

        val updateReady = StoreAppItemState(entry = entry, installed = installedV1, remote = remoteV2)
        assertEquals(AppUpdateStatus.UPDATE_AVAILABLE, updateReady.status)
        assertTrue(updateReady.isUpdateAvailable)

        val upToDate = StoreAppItemState(
            entry = entry,
            installed = installedV1.copy(versionCode = 2L, versionName = "1.1.0"),
            remote = remoteV2
        )
        assertEquals(AppUpdateStatus.UP_TO_DATE, upToDate.status)
        assertFalse(upToDate.isUpdateAvailable)
    }

    @Test
    fun orderBatchUpdateIds_alwaysSchedulesSelfStoreUpdateLast() {
        val remoteNew = RemoteOtaManifest(
            versionCode = 5L,
            versionName = "2.0.0",
            title = "Build #5",
            notes = "",
            apkDownloadUrl = "https://example.com/a.apk",
            apkFileName = "a.apk",
            apkSizeBytes = 1000L,
            publishedAt = ""
        )
        fun installedOld(pkg: String) = InstalledPackageInfo(
            packageName = pkg,
            versionCode = 1L,
            versionName = "1.0.0",
            installedLabel = pkg,
            certSha256 = "aa",
            firstInstallTimeMs = 1L,
            lastUpdateTimeMs = 1L,
            installerPackageName = null,
            canLaunch = true
        )

        val selfStore = StoreAppItemState(
            entry = CatalogAppEntry(
                id = "cekay-appstore",
                displayName = "AAA CeKay AppStore",
                subtitle = "",
                description = "",
                packageName = "de.cekay.appstore",
                githubRepo = "cekay79/cekay-appstore",
                isSelfStore = true,
                pinned = true
            ),
            installed = installedOld("de.cekay.appstore"),
            remote = remoteNew
        )
        val knx = StoreAppItemState(
            entry = CatalogAppEntry(
                id = "merten-knx-scanner",
                displayName = "Merten KNX Scanner",
                subtitle = "",
                description = "",
                packageName = "de.cekay.mertenknx",
                githubRepo = "cekay79/merten-knx-scanner",
                isSelfStore = false,
                pinned = true
            ),
            installed = installedOld("de.cekay.mertenknx"),
            remote = remoteNew
        )
        val sonos = StoreAppItemState(
            entry = CatalogAppEntry(
                id = "sonos-tv-lockwidget",
                displayName = "Sonos TV LockWidget",
                subtitle = "",
                description = "",
                packageName = "de.cekay.sonostvwidget",
                githubRepo = "cekay79/sonos-tv-lockwidget",
                isSelfStore = false,
                pinned = true
            ),
            installed = installedOld("de.cekay.sonostvwidget"),
            remote = remoteNew
        )

        val ordered = StoreViewModel.orderBatchUpdateIds(listOf(selfStore, sonos, knx))
        assertEquals(listOf("merten-knx-scanner", "sonos-tv-lockwidget", "cekay-appstore"), ordered)
    }

    @Test
    fun serializationRoundTrip_preservesCatalogAndHistoryRecords() {
        val entry = CatalogAppEntry(
            id = "custom-demo",
            displayName = "Custom Demo",
            subtitle = "Sub",
            description = "Desc",
            packageName = "de.cekay.custom",
            githubRepo = "cekay79/custom-demo",
            otaBranch = "ota",
            category = AppCategory.GAMES,
            accentHex = "#10b981",
            pinned = true
        )
        val restored = CatalogAppEntry.fromJson(entry.toJson())
        assertEquals("custom-demo", restored.id)
        assertEquals("#10B981", restored.accentHex)
        assertEquals(AppCategory.GAMES, restored.category)
        assertTrue(restored.pinned)

        val record = InstallHistoryRecord(
            id = "evt-1",
            appId = "merten-knx-scanner",
            appName = "Merten KNX Scanner",
            packageName = "de.cekay.mertenknx",
            action = InstallActionType.UPDATE,
            fromVersionName = "1.8.2",
            fromVersionCode = 12L,
            toVersionName = "1.8.3",
            toVersionCode = 13L,
            syncedToCloud = true
        )
        val restoredRec = InstallHistoryRecord.fromJson(record.toJson())
        assertEquals(record.id, restoredRec.id)
        assertEquals(InstallActionType.UPDATE, restoredRec.action)
        assertEquals(12L, restoredRec.fromVersionCode)
        assertEquals(13L, restoredRec.toVersionCode)
        assertTrue(restoredRec.syncedToCloud)
    }

    @Test
    fun sha256AndFormattingHelpers_produceExpectedOutput() {
        val digest = InstalledAppInspector.sha256Hex("cekay".toByteArray())
        assertEquals(64, digest.length)
        val shortFp = shortSha256Fingerprint(digest)
        assertNotNull(shortFp)
        assertTrue(shortFp.contains("…"))
        assertEquals("2,7 MB", formatByteSize(2835541L))
    }
}
