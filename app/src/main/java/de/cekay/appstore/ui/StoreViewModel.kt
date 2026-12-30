package de.cekay.appstore.ui

import android.app.Application
import android.content.pm.PackageInstaller
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import de.cekay.appstore.BuildConfig
import de.cekay.appstore.cloud.CloudDeviceSnapshot
import de.cekay.appstore.cloud.StoreCloudSync
import de.cekay.appstore.logging.LogLevel
import de.cekay.appstore.logging.RemoteDebugLogger
import de.cekay.appstore.model.AppCategory
import de.cekay.appstore.model.BuiltInCatalog
import de.cekay.appstore.model.CatalogAppEntry
import de.cekay.appstore.model.DiscoveredGitHubApp
import de.cekay.appstore.model.DownloadInstallPhase
import de.cekay.appstore.model.InstallActionType
import de.cekay.appstore.model.InstallHistoryRecord
import de.cekay.appstore.model.RemoteOtaManifest
import de.cekay.appstore.model.StoreAppItemState
import de.cekay.appstore.model.StoreFilter
import de.cekay.appstore.model.StoreTab
import de.cekay.appstore.store.ApkInstallerEngine
import de.cekay.appstore.store.GitHubOtaClient
import de.cekay.appstore.store.InstallDispatchOutcome
import de.cekay.appstore.store.InstallResultReceiver
import de.cekay.appstore.store.InstalledAppInspector
import de.cekay.appstore.store.LocalStoreStorage
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.File
import java.util.concurrent.ConcurrentHashMap

data class CachedApkFileSummary(
    val name: String,
    val sizeBytes: Long,
    val lastModifiedMs: Long
)

data class StoreUiState(
    val activeTab: StoreTab = StoreTab.CATALOG,
    val searchQuery: String = "",
    val selectedFilter: StoreFilter = StoreFilter.ALL,
    val apps: List<StoreAppItemState> = emptyList(),
    val isRefreshingAll: Boolean = false,
    val isBatchUpdating: Boolean = false,
    val batchRemainingIds: List<String> = emptyList(),
    val canInstallUnknownApps: Boolean = true,
    val lastCheckedTimeMs: Long = 0L,
    val installHistory: List<InstallHistoryRecord> = emptyList(),
    val cachedApks: List<CachedApkFileSummary> = emptyList(),
    val isDiscoveringGitHub: Boolean = false,
    val discoveredApps: List<DiscoveredGitHubApp> = emptyList(),
    val discoveryStatusMessage: String? = null,
    val hasLocalGitHubToken: Boolean = false,
    val syncedDevices: List<CloudDeviceSnapshot> = emptyList(),
    val selectedDetailAppId: String? = null,
    val isAddRepoSheetOpen: Boolean = false,
    val bannerMessage: String? = null
) {
    val updatesAvailableCount: Int
        get() = apps.count { it.isUpdateAvailable }

    val installedCount: Int
        get() = apps.count { it.isInstalled }
}

class StoreViewModel(application: Application) : AndroidViewModel(application) {

    private val appContext = application.applicationContext
    private val storage = LocalStoreStorage(appContext)

    private val _uiState = MutableStateFlow(StoreUiState())
    val uiState: StateFlow<StoreUiState> = _uiState.asStateFlow()

    private val activeDownloadJobs = ConcurrentHashMap<String, Job>()
    private val pendingInstallContext = ConcurrentHashMap<String, PendingInstallMeta>()
    private val batchQueue = ArrayDeque<String>()

    private data class PendingInstallMeta(
        val appId: String,
        val appName: String,
        val packageName: String,
        val actionType: InstallActionType,
        val fromVersionName: String?,
        val fromVersionCode: Long?,
        val toVersionName: String,
        val toVersionCode: Long,
        val apkPath: String,
        val usedClassicInstaller: Boolean = false
    )

    init {
        bootstrapInitialCatalog()
        observePackageInstallerCallbacks()
        RemoteDebugLogger.setOnUserSignedInListener { user ->
            viewModelScope.launch {
                val cloudRepos = StoreCloudSync.fetchCloudCustomRepos(user)
                if (cloudRepos.isNotEmpty()) {
                    mergeCloudCustomRepos(cloudRepos)
                }
                val cloudHistory = StoreCloudSync.fetchCloudInstallHistory(user)
                if (cloudHistory.isNotEmpty()) {
                    mergeCloudInstallHistory(cloudHistory)
                }
                val devices = StoreCloudSync.fetchSyncedDevices(user)
                _uiState.update { it.copy(syncedDevices = devices) }
                StoreCloudSync.syncDeviceInventorySnapshot(appContext, _uiState.value.apps)
            }
        }
        refreshAllApps(silent = true)
    }

    private fun bootstrapInitialCatalog() {
        val pinnedOverrides = storage.loadPinnedBuiltInIds()
        val builtInEntries = BuiltInCatalog.defaultApps.map { entry ->
            if (pinnedOverrides != null) {
                entry.copy(pinned = entry.id in pinnedOverrides)
            } else {
                entry
            }
        }
        val customEntries = storage.loadCustomRepos()
        val cachedManifests = storage.loadCachedManifests()
        val mergedEntries = mergeCatalogEntries(builtInEntries, customEntries)

        val initialStates = mergedEntries.map { entry ->
            val pkg = entry.packageName.ifBlank {
                cachedManifests[entry.id]?.manifestPackageName.orEmpty()
            }
            StoreAppItemState(
                entry = entry,
                installed = InstalledAppInspector.inspectInstalledPackage(appContext, pkg),
                remote = cachedManifests[entry.id]
            )
        }.toMutableList()

        // Also surface any locally installed de.cekay.* app not yet in the catalog
        val knownPkgsLower = initialStates.mapNotNull {
            it.effectivePackageName.takeIf { p -> p.isNotBlank() }?.lowercase()
        }.toSet()
        for (localInstalled in InstalledAppInspector.scanAllInstalledCekayPackages(appContext)) {
            if (localInstalled.packageName.lowercase() !in knownPkgsLower) {
                val slug = localInstalled.packageName.substringAfterLast('.')
                initialStates.add(
                    StoreAppItemState(
                        entry = CatalogAppEntry(
                            id = "local-$slug",
                            displayName = localInstalled.installedLabel,
                            subtitle = "Lokal installierte CeKay-App (${localInstalled.packageName})",
                            description = "Diese App wurde lokal auf dem Smartphone erkannt. Du kannst im Tab 'Quellen' das zugehörige GitHub-Repository verknüpfen.",
                            packageName = localInstalled.packageName,
                            githubRepo = "${BuildConfig.GITHUB_OWNER}/$slug",
                            otaBranch = "ota",
                            category = AppCategory.TOOLS,
                            accentHex = "#6366F1",
                            isBuiltIn = false
                        ),
                        installed = localInstalled
                    )
                )
            }
        }

        _uiState.update {
            it.copy(
                apps = sortStoreItems(initialStates),
                canInstallUnknownApps = ApkInstallerEngine.canInstallPackages(appContext),
                lastCheckedTimeMs = storage.loadLastFullCheckTimeMs(),
                installHistory = storage.loadInstallHistory(),
                cachedApks = readCachedApksSummary(),
                hasLocalGitHubToken = storage.loadGitHubToken().isNotBlank()
            )
        }
    }

    private fun observePackageInstallerCallbacks() {
        viewModelScope.launch {
            InstallResultReceiver.events.collect { event ->
                handleInstallerSessionEvent(event.appId, event.packageName, event.status, event.statusMessage)
            }
        }
    }

    private fun handleInstallerSessionEvent(
        appId: String,
        packageName: String,
        status: Int,
        statusMessage: String
    ) {
        val targetItem = _uiState.value.apps.firstOrNull {
            it.entry.id == appId || (packageName.isNotBlank() && it.effectivePackageName == packageName)
        } ?: return

        val resolvedId = targetItem.entry.id
        when (status) {
            PackageInstaller.STATUS_SUCCESS -> {
                onAppInstallationCompleted(resolvedId, targetItem.effectivePackageName)
            }
            PackageInstaller.STATUS_FAILURE_CONFLICT -> {
                val pending = pendingInstallContext[resolvedId]
                val installedInfo = InstalledAppInspector.inspectInstalledPackage(
                    appContext,
                    targetItem.effectivePackageName
                )
                val apkSha = pending?.apkPath?.let { path ->
                    runCatching {
                        InstalledAppInspector.inspectDownloadedApkArchive(appContext, File(path)).certSha256
                    }.getOrNull()
                } ?: "Neu signiert"
                updateAppPhase(
                    resolvedId,
                    DownloadInstallPhase.SignatureConflict(
                        installedSha256 = installedInfo?.certSha256 ?: " Vorhandener Key",
                        apkSha256 = apkSha,
                        cachedApkPath = pending?.apkPath.orEmpty()
                    )
                )
                advanceBatchQueueIfActive()
            }
            PackageInstaller.STATUS_FAILURE_ABORTED -> {
                pendingInstallContext.remove(resolvedId)
                updateAppPhase(resolvedId, DownloadInstallPhase.Idle)
                _uiState.update { it.copy(bannerMessage = "Installation abgebrochen (${targetItem.entry.displayName}).") }
                advanceBatchQueueIfActive()
            }
            else -> {
                pendingInstallContext.remove(resolvedId)
                val reason = statusMessage.ifBlank { "System-Installer Fehlercode $status" }
                updateAppPhase(resolvedId, DownloadInstallPhase.Failed(reason))
                advanceBatchQueueIfActive()
            }
        }
    }

    fun setActiveTab(tab: StoreTab) {
        _uiState.update { it.copy(activeTab = tab) }
        if (tab == StoreTab.UPDATES_HISTORY) {
            refreshApkCacheSummary()
        }
    }

    fun setSearchQuery(query: String) {
        _uiState.update { it.copy(searchQuery = query) }
    }

    fun setSelectedFilter(filter: StoreFilter) {
        _uiState.update { it.copy(selectedFilter = filter) }
    }

    fun openAppDetails(appId: String?) {
        _uiState.update { it.copy(selectedDetailAppId = appId) }
    }

    fun setAddRepoSheetOpen(open: Boolean) {
        _uiState.update { it.copy(isAddRepoSheetOpen = open) }
    }

    fun dismissBannerMessage() {
        _uiState.update { it.copy(bannerMessage = null) }
    }

    fun openUnknownSourcesPermissionSettings() {
        ApkInstallerEngine.openUnknownSourcesSettings(appContext)
    }

    fun onAppResumed() {
        val canInstallNow = ApkInstallerEngine.canInstallPackages(appContext)
        _uiState.update { it.copy(canInstallUnknownApps = canInstallNow) }

        refreshInstalledStatesOnly()

        for (item in _uiState.value.apps) {
            when (val phase = item.installPhase) {
                is DownloadInstallPhase.AwaitingInstallPermission -> {
                    if (canInstallNow) {
                        val pending = pendingInstallContext[item.entry.id]
                        if (pending != null && File(pending.apkPath).exists()) {
                            RemoteDebugLogger.log(
                                LogLevel.INFO,
                                "AutoResume",
                                "Installationsberechtigung erkannt – setze Installation von ${item.entry.displayName} fort."
                            )
                            dispatchApkFileToInstaller(item, File(pending.apkPath), forceClassic = false)
                        } else {
                            updateAppPhase(item.entry.id, DownloadInstallPhase.Idle)
                        }
                    }
                }
                is DownloadInstallPhase.AwaitingUninstallForMigration -> {
                    val stillInstalled = InstalledAppInspector.inspectInstalledPackage(
                        appContext,
                        item.effectivePackageName
                    ) != null
                    if (!stillInstalled) {
                        val apkFile = File(phase.cachedApkPath)
                        if (apkFile.exists()) {
                            RemoteDebugLogger.log(
                                LogLevel.INFO,
                                "AutoMigration",
                                "Alte Signatur von ${item.entry.displayName} entfernt – starte saubere Neuinstallation."
                            )
                            dispatchApkFileToInstaller(item.copy(installed = null), apkFile, forceClassic = false)
                        } else {
                            downloadAndInstallApp(item.entry.id)
                        }
                    }
                }
                is DownloadInstallPhase.Installing -> {
                    val pending = pendingInstallContext[item.entry.id]
                    if (pending != null && pending.usedClassicInstaller) {
                        val nowPkg = InstalledAppInspector.inspectInstalledPackage(
                            appContext,
                            item.effectivePackageName
                        )
                        if (nowPkg != null && nowPkg.versionCode >= pending.toVersionCode) {
                            onAppInstallationCompleted(item.entry.id, item.effectivePackageName)
                        } else {
                            pendingInstallContext.remove(item.entry.id)
                            updateAppPhase(item.entry.id, DownloadInstallPhase.Idle)
                            advanceBatchQueueIfActive()
                        }
                    }
                }
                else -> {}
            }
        }
    }

    fun onSystemPackageChanged(changedPackageName: String?) {
        refreshInstalledStatesOnly()
        if (changedPackageName.isNullOrBlank()) return

        val matched = _uiState.value.apps.firstOrNull {
            it.effectivePackageName.equals(changedPackageName, ignoreCase = true)
        } ?: return

        val phase = matched.installPhase
        val nowInstalled = InstalledAppInspector.inspectInstalledPackage(appContext, changedPackageName)

        if (phase is DownloadInstallPhase.AwaitingUninstallForMigration && nowInstalled == null) {
            val cachedFile = File(phase.cachedApkPath)
            if (cachedFile.exists()) {
                RemoteDebugLogger.log(
                    LogLevel.INFO,
                    "AutoMigration",
                    "Paket $changedPackageName deinstalliert – starte sofortige Installation des neuen Builds!"
                )
                dispatchApkFileToInstaller(matched.copy(installed = null), cachedFile, forceClassic = false)
                return
            }
        }

        if (nowInstalled != null && pendingInstallContext.containsKey(matched.entry.id)) {
            onAppInstallationCompleted(matched.entry.id, changedPackageName)
        }
    }

    private fun onAppInstallationCompleted(appId: String, packageName: String) {
        // Atomic removal prevents double-advancing batchQueue when both STATUS_SUCCESS and ACTION_PACKAGE_REPLACED fire
        val pending = pendingInstallContext.remove(appId)
        val refreshedPkg = InstalledAppInspector.inspectInstalledPackage(appContext, packageName)
        if (pending == null) {
            if (refreshedPkg != null) {
                _uiState.update { state ->
                    state.copy(
                        apps = sortStoreItems(
                            state.apps.map {
                                if (it.entry.id == appId) it.copy(installed = refreshedPkg) else it
                            }
                        )
                    )
                }
            }
            return
        }

        _uiState.update { state ->
            val updatedApps = state.apps.map { item ->
                if (item.entry.id == appId) {
                    val labelVersion = refreshedPkg?.let { "v${it.versionName} (#${it.versionCode})" }
                        ?: "v${pending.toVersionName} (#${pending.toVersionCode})"
                    item.copy(
                        installed = refreshedPkg ?: item.installed,
                        installPhase = DownloadInstallPhase.Completed("Aktuell: $labelVersion")
                    )
                } else {
                    item
                }
            }
            state.copy(
                apps = sortStoreItems(updatedApps),
                bannerMessage = "✅ ${pending.appName} erfolgreich installiert!"
            )
        }

        val record = InstallHistoryRecord(
            appId = pending.appId,
            appName = pending.appName,
            packageName = pending.packageName,
            action = pending.actionType,
            fromVersionName = pending.fromVersionName,
            fromVersionCode = pending.fromVersionCode,
            toVersionName = refreshedPkg?.versionName ?: pending.toVersionName,
            toVersionCode = refreshedPkg?.versionCode ?: pending.toVersionCode
        )
        appendInstallHistoryRecord(record)

        viewModelScope.launch {
            StoreCloudSync.syncDeviceInventorySnapshot(appContext, _uiState.value.apps)
        }
        advanceBatchQueueIfActive()
    }

    private fun appendInstallHistoryRecord(record: InstallHistoryRecord) {
        val updated = (listOf(record) + _uiState.value.installHistory).take(80)
        storage.saveInstallHistory(updated)
        _uiState.update { it.copy(installHistory = updated) }

        viewModelScope.launch {
            val synced = StoreCloudSync.pushInstallHistoryEvent(record)
            if (synced) {
                val marked = _uiState.value.installHistory.map {
                    if (it.id == record.id) it.copy(syncedToCloud = true) else it
                }
                storage.saveInstallHistory(marked)
                _uiState.update { it.copy(installHistory = marked) }
            }
        }
    }

    fun refreshInstalledStatesOnly() {
        _uiState.update { state ->
            val updated = state.apps.map { item ->
                val pkg = item.effectivePackageName
                val installed = if (pkg.isNotBlank()) {
                    InstalledAppInspector.inspectInstalledPackage(appContext, pkg)
                } else {
                    null
                }
                item.copy(installed = installed)
            }
            state.copy(apps = sortStoreItems(updated))
        }
    }

    fun refreshAllApps(silent: Boolean = false) {
        if (_uiState.value.isRefreshingAll) return
        val token = storage.loadGitHubToken().takeIf { it.isNotBlank() }

        _uiState.update { state ->
            state.copy(
                isRefreshingAll = true,
                canInstallUnknownApps = ApkInstallerEngine.canInstallPackages(appContext),
                apps = state.apps.map { it.copy(isCheckingRemote = true, remoteError = null) }
            )
        }

        viewModelScope.launch {
            val currentItems = _uiState.value.apps
            val results: List<Pair<String, Result<RemoteOtaManifest>>> = coroutineScope {
                currentItems.map { item ->
                    async {
                        val res = runCatching {
                            GitHubOtaClient.fetchAppManifest(
                                entry = item.entry,
                                storage = storage,
                                githubToken = token
                            )
                        }
                        item.entry.id to res
                    }
                }.awaitAll()
            }

            val resultMap = results.toMap()
            val now = System.currentTimeMillis()
            storage.saveLastFullCheckTimeMs(now)

            _uiState.update { state ->
                val nextApps = state.apps.map { item ->
                    val outcome = resultMap[item.entry.id]
                    val manifest = outcome?.getOrNull()
                    if (manifest != null) {
                        storage.saveCachedManifest(item.entry.id, manifest)
                    }
                    val resolvedPkg = item.entry.packageName.ifBlank {
                        manifest?.manifestPackageName.orEmpty()
                    }
                    val refreshedInstalled = if (resolvedPkg.isNotBlank()) {
                        InstalledAppInspector.inspectInstalledPackage(appContext, resolvedPkg)
                    } else {
                        item.installed
                    }
                    item.copy(
                        entry = if (item.entry.packageName.isBlank() && resolvedPkg.isNotBlank()) {
                            item.entry.copy(packageName = resolvedPkg)
                        } else {
                            item.entry
                        },
                        installed = refreshedInstalled,
                        remote = manifest ?: item.remote,
                        isCheckingRemote = false,
                        remoteError = outcome?.exceptionOrNull()?.message
                    )
                }
                val sorted = sortStoreItems(nextApps)
                val updatesCount = sorted.count { it.isUpdateAvailable }
                state.copy(
                    isRefreshingAll = false,
                    lastCheckedTimeMs = now,
                    apps = sorted,
                    bannerMessage = if (!silent) {
                        if (updatesCount > 0) {
                            "🚀 $updatesCount Update(s) gefunden!"
                        } else {
                            "Alle geprüften Apps sind auf dem neuesten Stand."
                        }
                    } else {
                        state.bannerMessage
                    }
                )
            }

            RemoteDebugLogger.log(
                LogLevel.INFO,
                "CatalogSync",
                "OTA-Katalog geprüft: ${_uiState.value.apps.size} Apps, ${_uiState.value.updatesAvailableCount} Update(s) verfügbar."
            )
            StoreCloudSync.syncDeviceInventorySnapshot(appContext, _uiState.value.apps)
        }
    }

    fun refreshSingleApp(appId: String) {
        val item = _uiState.value.apps.firstOrNull { it.entry.id == appId } ?: return
        val token = storage.loadGitHubToken().takeIf { it.isNotBlank() }

        _uiState.update { state ->
            state.copy(
                apps = state.apps.map {
                    if (it.entry.id == appId) it.copy(isCheckingRemote = true, remoteError = null) else it
                }
            )
        }

        viewModelScope.launch {
            val outcome = runCatching {
                GitHubOtaClient.fetchAppManifest(item.entry, storage, token)
            }
            val manifest = outcome.getOrNull()
            if (manifest != null) {
                storage.saveCachedManifest(appId, manifest)
            }
            _uiState.update { state ->
                val updated = state.apps.map { current ->
                    if (current.entry.id != appId) return@map current
                    val pkg = current.entry.packageName.ifBlank { manifest?.manifestPackageName.orEmpty() }
                    current.copy(
                        installed = InstalledAppInspector.inspectInstalledPackage(appContext, pkg),
                        remote = manifest ?: current.remote,
                        isCheckingRemote = false,
                        remoteError = outcome.exceptionOrNull()?.message
                    )
                }
                state.copy(apps = sortStoreItems(updated))
            }
        }
    }

    fun updateAllAvailableApps() {
        val updatableIds = orderBatchUpdateIds(_uiState.value.apps)
        if (updatableIds.isEmpty()) {
            _uiState.update { it.copy(bannerMessage = "Keine offenen Updates vorhanden.") }
            return
        }

        synchronized(batchQueue) {
            batchQueue.clear()
            updatableIds.forEach { batchQueue.addLast(it) }
        }

        _uiState.update { state ->
            state.copy(
                isBatchUpdating = true,
                batchRemainingIds = updatableIds,
                apps = state.apps.map { item ->
                    if (item.entry.id in updatableIds) {
                        item.copy(installPhase = DownloadInstallPhase.Queued)
                    } else {
                        item
                    }
                }
            )
        }

        RemoteDebugLogger.log(
            LogLevel.INFO,
            "BatchUpdate",
            "Starte Batch-Update für ${updatableIds.size} App(s): ${updatableIds.joinToString()}"
        )
        advanceBatchQueueIfActive()
    }

    private fun advanceBatchQueueIfActive() {
        val nextId: String? = synchronized(batchQueue) {
            if (batchQueue.isEmpty()) null else batchQueue.removeFirst()
        }
        if (nextId == null) {
            _uiState.update {
                it.copy(
                    isBatchUpdating = false,
                    batchRemainingIds = emptyList()
                )
            }
            return
        }
        val remainingSnapshot = synchronized(batchQueue) { batchQueue.toList() }
        _uiState.update { it.copy(batchRemainingIds = listOf(nextId) + remainingSnapshot) }
        downloadAndInstallApp(nextId)
    }

    fun cancelDownloadOrQueue(appId: String) {
        activeDownloadJobs.remove(appId)?.cancel()
        pendingInstallContext.remove(appId)
        synchronized(batchQueue) {
            batchQueue.remove(appId)
        }
        updateAppPhase(appId, DownloadInstallPhase.Idle)
    }

    fun downloadAndInstallApp(
        appId: String,
        forceClassicInstaller: Boolean = false
    ) {
        val item = _uiState.value.apps.firstOrNull { it.entry.id == appId } ?: return
        val remote = item.remote
        if (remote == null || remote.apkDownloadUrl.isBlank()) {
            updateAppPhase(appId, DownloadInstallPhase.Failed("Keine APK-Download-URL verfügbar."))
            advanceBatchQueueIfActive()
            return
        }

        activeDownloadJobs.remove(appId)?.cancel()
        val token = storage.loadGitHubToken().takeIf { it.isNotBlank() }

        val job = viewModelScope.launch {
            updateAppPhase(
                appId,
                DownloadInstallPhase.Downloading(
                    progressPercent = 0,
                    downloadedBytes = 0L,
                    totalBytes = remote.apkSizeBytes
                )
            )
            try {
                val apkFile = GitHubOtaClient.downloadApkToCache(
                    context = appContext,
                    appId = appId,
                    versionCode = remote.versionCode,
                    downloadUrl = remote.apkDownloadUrl,
                    expectedBytes = remote.apkSizeBytes,
                    githubToken = token,
                    onProgress = { pct, downloaded, total ->
                        updateAppPhase(
                            appId,
                            DownloadInstallPhase.Downloading(
                                progressPercent = pct,
                                downloadedBytes = downloaded,
                                totalBytes = total
                            )
                        )
                    }
                )
                refreshApkCacheSummary()
                updateAppPhase(appId, DownloadInstallPhase.Verifying)

                val archiveMeta = InstalledAppInspector.inspectDownloadedApkArchive(appContext, apkFile)

                // Persist discovered packageName if custom entry didn't know it yet
                var workingItem = item
                if (workingItem.entry.packageName.isBlank() && archiveMeta.packageName.isNotBlank()) {
                    workingItem = updateCatalogPackageName(appId, archiveMeta.packageName) ?: workingItem
                }

                val currentInstalled = InstalledAppInspector.inspectInstalledPackage(
                    appContext,
                    archiveMeta.packageName
                )
                workingItem = workingItem.copy(installed = currentInstalled)

                // Pre-flight signing certificate check to catch VM keystore rotation cleanly!
                if (currentInstalled != null &&
                    !currentInstalled.certSha256.isNullOrBlank() &&
                    !archiveMeta.certSha256.isNullOrBlank() &&
                    !currentInstalled.certSha256.equals(archiveMeta.certSha256, ignoreCase = true)
                ) {
                    RemoteDebugLogger.log(
                        LogLevel.WARN,
                        "SignatureCheck",
                        "Signatur-Wechsel erkannt bei ${workingItem.entry.displayName} (Installiert=${currentInstalled.certSha256.take(12)} != APK=${archiveMeta.certSha256.take(12)})"
                    )
                    updateAppPhase(
                        appId,
                        DownloadInstallPhase.SignatureConflict(
                            installedSha256 = currentInstalled.certSha256,
                            apkSha256 = archiveMeta.certSha256,
                            cachedApkPath = apkFile.absolutePath
                        )
                    )
                    advanceBatchQueueIfActive()
                    return@launch
                }

                val actionType = when {
                    currentInstalled == null -> InstallActionType.INSTALL
                    archiveMeta.versionCode > currentInstalled.versionCode -> InstallActionType.UPDATE
                    else -> InstallActionType.REINSTALL
                }

                pendingInstallContext[appId] = PendingInstallMeta(
                    appId = appId,
                    appName = workingItem.entry.displayName,
                    packageName = archiveMeta.packageName,
                    actionType = actionType,
                    fromVersionName = currentInstalled?.versionName,
                    fromVersionCode = currentInstalled?.versionCode,
                    toVersionName = archiveMeta.versionName,
                    toVersionCode = archiveMeta.versionCode,
                    apkPath = apkFile.absolutePath
                )

                dispatchApkFileToInstaller(
                    item = workingItem.copy(
                        entry = workingItem.entry.copy(packageName = archiveMeta.packageName)
                    ),
                    apkFile = apkFile,
                    forceClassic = forceClassicInstaller
                )
            } catch (t: kotlinx.coroutines.CancellationException) {
                throw t
            } catch (t: Throwable) {
                RemoteDebugLogger.log(
                    LogLevel.ERROR,
                    "DownloadInstall",
                    "Fehler bei ${item.entry.displayName}: ${t.message}"
                )
                updateAppPhase(appId, DownloadInstallPhase.Failed(t.message ?: "Download fehlgeschlagen"))
                advanceBatchQueueIfActive()
            } finally {
                activeDownloadJobs.remove(appId)
            }
        }
        activeDownloadJobs[appId] = job
    }

    private fun dispatchApkFileToInstaller(
        item: StoreAppItemState,
        apkFile: File,
        forceClassic: Boolean
    ) {
        val appId = item.entry.id
        val targetPkg = item.effectivePackageName
        when (
            val outcome = ApkInstallerEngine.installApkViaSessionOrFallback(
                context = appContext,
                appId = appId,
                targetPackageName = targetPkg,
                apkFile = apkFile,
                forceClassicViewIntent = forceClassic
            )
        ) {
            is InstallDispatchOutcome.NeedsUnknownSourcesPermission -> {
                _uiState.update { it.copy(canInstallUnknownApps = false) }
                updateAppPhase(appId, DownloadInstallPhase.AwaitingInstallPermission)
            }
            is InstallDispatchOutcome.SessionCommitted -> {
                updateAppPhase(appId, DownloadInstallPhase.Installing)
            }
            is InstallDispatchOutcome.ClassicInstallerLaunched -> {
                pendingInstallContext.computeIfPresent(appId) { _, meta ->
                    meta.copy(usedClassicInstaller = true)
                }
                updateAppPhase(appId, DownloadInstallPhase.Installing)
            }
            is InstallDispatchOutcome.Failed -> {
                pendingInstallContext.remove(appId)
                updateAppPhase(appId, DownloadInstallPhase.Failed(outcome.reason))
                advanceBatchQueueIfActive()
            }
        }
    }

    fun startCleanReinstallForSignatureConflict(appId: String) {
        val item = _uiState.value.apps.firstOrNull { it.entry.id == appId } ?: return
        val conflict = item.installPhase as? DownloadInstallPhase.SignatureConflict ?: return
        val apkFile = File(conflict.cachedApkPath)
        if (!apkFile.exists()) {
            downloadAndInstallApp(appId)
            return
        }

        val archiveMeta = runCatching {
            InstalledAppInspector.inspectDownloadedApkArchive(appContext, apkFile)
        }.getOrNull()

        val targetPkg = item.effectivePackageName.ifBlank { archiveMeta?.packageName.orEmpty() }
        if (targetPkg.isBlank()) return

        pendingInstallContext[appId] = PendingInstallMeta(
            appId = appId,
            appName = item.entry.displayName,
            packageName = targetPkg,
            actionType = InstallActionType.CLEAN_REINSTALL,
            fromVersionName = item.installed?.versionName,
            fromVersionCode = item.installed?.versionCode,
            toVersionName = archiveMeta?.versionName ?: item.remote?.versionName ?: "?",
            toVersionCode = archiveMeta?.versionCode ?: item.remote?.versionCode ?: 1L,
            apkPath = apkFile.absolutePath
        )

        updateAppPhase(appId, DownloadInstallPhase.AwaitingUninstallForMigration(apkFile.absolutePath))
        ApkInstallerEngine.launchPackageUninstall(appContext, targetPkg)
    }

    fun launchApp(appId: String) {
        val item = _uiState.value.apps.firstOrNull { it.entry.id == appId } ?: return
        val launched = ApkInstallerEngine.launchInstalledApp(appContext, item.effectivePackageName)
        if (!launched) {
            _uiState.update {
                it.copy(bannerMessage = "${item.entry.displayName} besitzt keine direkte Start-Activity (z. B. Widget/Service).")
            }
        }
    }

    fun uninstallApp(appId: String) {
        val item = _uiState.value.apps.firstOrNull { it.entry.id == appId } ?: return
        ApkInstallerEngine.launchPackageUninstall(appContext, item.effectivePackageName)
    }

    fun openSystemAppInfo(appId: String) {
        val item = _uiState.value.apps.firstOrNull { it.entry.id == appId } ?: return
        ApkInstallerEngine.openSystemAppDetails(appContext, item.effectivePackageName)
    }

    fun togglePinApp(appId: String) {
        var toggledEntry: CatalogAppEntry? = null
        _uiState.update { state ->
            val updated = state.apps.map { item ->
                if (item.entry.id == appId) {
                    val nextEntry = item.entry.copy(pinned = !item.entry.pinned)
                    toggledEntry = nextEntry
                    item.copy(entry = nextEntry)
                } else {
                    item
                }
            }
            state.copy(apps = sortStoreItems(updated))
        }
        persistCatalogChanges()
        val entry = toggledEntry
        if (entry != null && !entry.isBuiltIn) {
            viewModelScope.launch { StoreCloudSync.upsertCustomRepo(entry) }
        }
    }

    fun scanGitHubForNewCekayApps() {
        if (_uiState.value.isDiscoveringGitHub) return
        val token = storage.loadGitHubToken().takeIf { it.isNotBlank() }
        val knownReposLower = _uiState.value.apps
            .map { it.entry.githubRepo.lowercase() }
            .toSet()

        _uiState.update {
            it.copy(
                isDiscoveringGitHub = true,
                discoveryStatusMessage = "Scanne GitHub-Account ${BuildConfig.GITHUB_OWNER} nach Repositories mit OTA-Branch..."
            )
        }

        viewModelScope.launch {
            try {
                val found = GitHubOtaClient.discoverCekayAndroidRepos(
                    owner = BuildConfig.GITHUB_OWNER,
                    knownReposLower = knownReposLower,
                    storage = storage,
                    githubToken = token
                )
                val statusMsg = if (found.isEmpty()) {
                    "Alle öffentlichen Android-OTA-Apps von ${BuildConfig.GITHUB_OWNER} sind bereits im Katalog enthalten."
                } else {
                    "🎉 ${found.size} weitere Android-OTA-App(s) auf GitHub entdeckt!"
                }
                _uiState.update {
                    it.copy(
                        isDiscoveringGitHub = false,
                        discoveredApps = found,
                        discoveryStatusMessage = statusMsg
                    )
                }
                RemoteDebugLogger.log(LogLevel.INFO, "Discovery", statusMsg)
            } catch (t: Throwable) {
                val err = "GitHub-Scan fehlgeschlagen: ${t.message}"
                _uiState.update {
                    it.copy(
                        isDiscoveringGitHub = false,
                        discoveryStatusMessage = err
                    )
                }
                RemoteDebugLogger.log(LogLevel.WARN, "Discovery", err)
            }
        }
    }

    fun importDiscoveredApp(discovered: DiscoveredGitHubApp) {
        addCustomRepository(
            githubRepoRaw = discovered.repoFullName,
            otaBranchRaw = "ota",
            displayNameRaw = discovered.detectedDisplayName,
            packageNameRaw = discovered.detectedPackageName,
            descriptionRaw = discovered.description,
            category = AppCategory.TOOLS
        )
        _uiState.update { state ->
            state.copy(
                discoveredApps = state.discoveredApps.filterNot {
                    it.repoFullName.equals(discovered.repoFullName, ignoreCase = true)
                }
            )
        }
    }

    fun addCustomRepository(
        githubRepoRaw: String,
        otaBranchRaw: String,
        displayNameRaw: String,
        packageNameRaw: String,
        descriptionRaw: String,
        category: AppCategory
    ) {
        val cleanRepo = githubRepoRaw.trim()
            .removePrefix("https://github.com/")
            .removeSuffix(".git")
            .trim('/')
        if (!cleanRepo.contains('/') || cleanRepo.length < 3) {
            _uiState.update { it.copy(bannerMessage = "Bitte gültiges GitHub-Repository im Format owner/repo angeben.") }
            return
        }

        val branch = otaBranchRaw.trim().ifBlank { "ota" }
        val repoSlug = cleanRepo.substringAfterLast('/')
        val appId = if (cleanRepo.startsWith("${BuildConfig.GITHUB_OWNER}/", ignoreCase = true)) {
            repoSlug.lowercase().replace(Regex("[^a-z0-9._-]+"), "-")
        } else {
            CatalogAppEntry.slugifyRepo(cleanRepo)
        }

        val token = storage.loadGitHubToken().takeIf { it.isNotBlank() }

        viewModelScope.launch {
            val (probedManifest, metaPair) = GitHubOtaClient.probeSingleRepoMetadata(
                githubRepo = cleanRepo,
                otaBranch = branch,
                githubToken = token
            )
            val (detectedPkg, detectedName) = metaPair
            val finalPkg = packageNameRaw.trim().ifBlank { detectedPkg.orEmpty() }
            val finalName = displayNameRaw.trim().ifBlank { detectedName ?: repoSlug }

            val newEntry = CatalogAppEntry(
                id = appId,
                displayName = finalName,
                subtitle = "$cleanRepo · Branch '$branch'",
                description = descriptionRaw.trim().ifBlank {
                    probedManifest?.notes?.take(240).orEmpty()
                },
                packageName = finalPkg,
                githubRepo = cleanRepo,
                otaBranch = branch,
                category = category,
                accentHex = "#0EA5E9",
                isBuiltIn = false,
                pinned = false
            )

            if (probedManifest != null) {
                storage.saveCachedManifest(appId, probedManifest)
            }

            val installed = if (finalPkg.isNotBlank()) {
                InstalledAppInspector.inspectInstalledPackage(appContext, finalPkg)
            } else {
                null
            }

            _uiState.update { state ->
                val withoutExisting = state.apps.filterNot {
                    it.entry.id == appId || it.entry.githubRepo.equals(cleanRepo, ignoreCase = true)
                }
                val nextApps = withoutExisting + StoreAppItemState(
                    entry = newEntry,
                    installed = installed,
                    remote = probedManifest
                )
                state.copy(
                    apps = sortStoreItems(nextApps),
                    isAddRepoSheetOpen = false,
                    bannerMessage = "➕ ${newEntry.displayName} zum AppStore hinzugefügt."
                )
            }

            persistCatalogChanges()
            StoreCloudSync.upsertCustomRepo(newEntry)
            if (probedManifest == null) {
                refreshSingleApp(appId)
            }
        }
    }

    fun removeCustomRepository(appId: String) {
        val target = _uiState.value.apps.firstOrNull { it.entry.id == appId } ?: return
        if (target.entry.isBuiltIn) return

        _uiState.update { state ->
            state.copy(
                apps = state.apps.filterNot { it.entry.id == appId },
                selectedDetailAppId = state.selectedDetailAppId?.takeIf { it != appId },
                bannerMessage = "${target.entry.displayName} aus Quellen entfernt."
            )
        }
        persistCatalogChanges()
        viewModelScope.launch {
            StoreCloudSync.deleteCustomRepo(appId)
        }
    }

    fun saveLocalGitHubToken(token: String) {
        storage.saveGitHubToken(token)
        val hasToken = token.trim().isNotBlank()
        _uiState.update {
            it.copy(
                hasLocalGitHubToken = hasToken,
                bannerMessage = if (hasToken) {
                    "Lokaler GitHub-Token gespeichert (5.000 API-Calls/h & Private-Repos aktiv)."
                } else {
                    "Lokaler GitHub-Token entfernt."
                }
            )
        }
    }

    fun clearLocalApkCache() {
        val freedBytes = GitHubOtaClient.clearApkCache(appContext)
        refreshApkCacheSummary()
        _uiState.update {
            it.copy(
                bannerMessage = "APK-Cache geleert (${de.cekay.appstore.model.formatByteSize(freedBytes)} freigegeben)."
            )
        }
    }

    private fun refreshApkCacheSummary() {
        _uiState.update { it.copy(cachedApks = readCachedApksSummary()) }
    }

    private fun readCachedApksSummary(): List<CachedApkFileSummary> {
        return GitHubOtaClient.listCachedApkFiles(appContext).map {
            CachedApkFileSummary(
                name = it.name,
                sizeBytes = it.length(),
                lastModifiedMs = it.lastModified()
            )
        }
    }

    private fun updateCatalogPackageName(appId: String, detectedPkg: String): StoreAppItemState? {
        var updatedItem: StoreAppItemState? = null
        _uiState.update { state ->
            val updatedList = state.apps.map { item ->
                if (item.entry.id == appId) {
                    val next = item.copy(entry = item.entry.copy(packageName = detectedPkg))
                    updatedItem = next
                    next
                } else {
                    item
                }
            }
            state.copy(apps = updatedList)
        }
        persistCatalogChanges()
        updatedItem?.entry?.takeIf { !it.isBuiltIn }?.let { entry ->
            viewModelScope.launch { StoreCloudSync.upsertCustomRepo(entry) }
        }
        return updatedItem
    }

    private fun persistCatalogChanges() {
        val allEntries = _uiState.value.apps.map { it.entry }
        val customOnly = allEntries.filter { !it.isBuiltIn && !it.id.startsWith("local-") }
        val pinnedBuiltIn = allEntries.filter { it.isBuiltIn && it.pinned }.map { it.id }.toSet()
        storage.saveCustomRepos(customOnly)
        storage.savePinnedBuiltInIds(pinnedBuiltIn)
    }

    private fun mergeCloudCustomRepos(cloudRepos: List<CatalogAppEntry>) {
        val cachedManifests = storage.loadCachedManifests()
        _uiState.update { state ->
            val existingById = state.apps.associateBy { it.entry.id }.toMutableMap()
            for (cloudEntry in cloudRepos) {
                if (existingById.containsKey(cloudEntry.id)) continue
                val installed = InstalledAppInspector.inspectInstalledPackage(
                    appContext,
                    cloudEntry.packageName
                )
                existingById[cloudEntry.id] = StoreAppItemState(
                    entry = cloudEntry,
                    installed = installed,
                    remote = cachedManifests[cloudEntry.id]
                )
            }
            state.copy(apps = sortStoreItems(existingById.values.toList()))
        }
        persistCatalogChanges()
    }

    private fun mergeCloudInstallHistory(cloudRecords: List<InstallHistoryRecord>) {
        val byId = LinkedHashMap<String, InstallHistoryRecord>()
        for (item in (_uiState.value.installHistory + cloudRecords).sortedByDescending { it.timestampMs }) {
            byId.putIfAbsent(item.id, item)
        }
        val merged = byId.values.take(80)
        storage.saveInstallHistory(merged)
        _uiState.update { it.copy(installHistory = merged) }
    }

    private fun updateAppPhase(appId: String, phase: DownloadInstallPhase) {
        _uiState.update { state ->
            state.copy(
                apps = state.apps.map { item ->
                    if (item.entry.id == appId) item.copy(installPhase = phase) else item
                }
            )
        }
    }

    companion object {
        internal fun mergeCatalogEntries(
            builtIn: List<CatalogAppEntry>,
            custom: List<CatalogAppEntry>
        ): List<CatalogAppEntry> {
            val map = LinkedHashMap<String, CatalogAppEntry>()
            builtIn.forEach { map[it.id] = it }
            custom.forEach { entry ->
                val duplicateBuiltIn = builtIn.any {
                    it.id.equals(entry.id, ignoreCase = true) ||
                        it.githubRepo.equals(entry.githubRepo, ignoreCase = true)
                }
                if (!duplicateBuiltIn) {
                    map[entry.id] = entry
                }
            }
            return map.values.toList()
        }

        internal fun orderBatchUpdateIds(items: List<StoreAppItemState>): List<String> {
            // Regular apps update first; CeKay AppStore self-update runs LAST so Android does not kill the batch process!
            return items
                .filter { it.isUpdateAvailable }
                .sortedWith(
                    compareBy<StoreAppItemState> { it.entry.isSelfStore }
                        .thenByDescending { it.entry.pinned }
                        .thenBy { it.entry.displayName.lowercase() }
                )
                .map { it.entry.id }
        }

        internal fun sortStoreItems(items: List<StoreAppItemState>): List<StoreAppItemState> {
            return items.sortedWith(
                compareByDescending<StoreAppItemState> { it.isUpdateAvailable }
                    .thenByDescending { it.entry.pinned }
                    .thenByDescending { it.isInstalled }
                    .thenBy { it.entry.isSelfStore }
                    .thenBy { it.entry.displayName.lowercase() }
            )
        }
    }
}
