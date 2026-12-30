package de.cekay.appstore.ui

import android.app.Activity
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Clear
import androidx.compose.material.icons.outlined.CloudSync
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.DeleteSweep
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.Explore
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Storefront
import androidx.compose.material.icons.outlined.SystemUpdate
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import de.cekay.appstore.BuildConfig
import de.cekay.appstore.auth.GoogleAuthHelper
import de.cekay.appstore.logging.LogLevel
import de.cekay.appstore.logging.RemoteDebugLogger
import de.cekay.appstore.model.AppCategory
import de.cekay.appstore.model.AppUpdateStatus
import de.cekay.appstore.model.DownloadInstallPhase
import de.cekay.appstore.model.InstallActionType
import de.cekay.appstore.model.StoreAppItemState
import de.cekay.appstore.model.StoreFilter
import de.cekay.appstore.model.StoreTab
import de.cekay.appstore.model.formatByteSize
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CeKayStoreScreen(viewModel: StoreViewModel) {
    val state by viewModel.uiState.collectAsState()

    val selectedDetailItem = remember(state.apps, state.selectedDetailAppId) {
        state.selectedDetailAppId?.let { id -> state.apps.firstOrNull { it.entry.id == id } }
    }

    Scaffold(
        containerColor = StoreBgDark,
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = StoreBgDark,
                    titleContentColor = StoreTextPrimary
                ),
                title = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column {
                            Text(
                                text = "CeKay AppStore",
                                fontWeight = FontWeight.ExtraBold,
                                fontSize = 20.sp
                            )
                            Text(
                                text = "v${BuildConfig.VERSION_NAME} (#${BuildConfig.VERSION_CODE}) · ${state.installedCount}/${state.apps.size} installiert",
                                fontSize = 11.sp,
                                color = StoreTextSecondary
                            )
                        }
                    }
                },
                actions = {
                    IconButton(
                        onClick = { viewModel.refreshAllApps(silent = false) },
                        enabled = !state.isRefreshingAll
                    ) {
                        if (state.isRefreshingAll) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(20.dp),
                                strokeWidth = 2.dp,
                                color = StorePrimaryBlue
                            )
                        } else {
                            Icon(
                                imageVector = Icons.Outlined.Refresh,
                                contentDescription = "Alle Apps auf Updates prüfen",
                                tint = StoreTextPrimary
                            )
                        }
                    }
                }
            )
        },
        floatingActionButton = {
            if (state.activeTab == StoreTab.SOURCES) {
                FloatingActionButton(
                    onClick = { viewModel.setAddRepoSheetOpen(true) },
                    containerColor = StorePrimaryBlue,
                    contentColor = Color.White
                ) {
                    Icon(Icons.Outlined.Add, contentDescription = "GitHub-Quelle hinzufügen")
                }
            }
        },
        bottomBar = {
            NavigationBar(containerColor = StoreSurfaceDark) {
                NavigationBarItem(
                    selected = state.activeTab == StoreTab.CATALOG,
                    onClick = { viewModel.setActiveTab(StoreTab.CATALOG) },
                    icon = { Icon(Icons.Outlined.Storefront, contentDescription = null) },
                    label = { Text(StoreTab.CATALOG.labelDe) }
                )
                NavigationBarItem(
                    selected = state.activeTab == StoreTab.UPDATES_HISTORY,
                    onClick = { viewModel.setActiveTab(StoreTab.UPDATES_HISTORY) },
                    icon = {
                        BadgedBox(
                            badge = {
                                if (state.updatesAvailableCount > 0) {
                                    Badge(containerColor = StoreUpdateGreen) {
                                        Text("${state.updatesAvailableCount}", color = Color.Black)
                                    }
                                }
                            }
                        ) {
                            Icon(Icons.Outlined.SystemUpdate, contentDescription = null)
                        }
                    },
                    label = { Text(StoreTab.UPDATES_HISTORY.labelDe) }
                )
                NavigationBarItem(
                    selected = state.activeTab == StoreTab.SOURCES,
                    onClick = { viewModel.setActiveTab(StoreTab.SOURCES) },
                    icon = { Icon(Icons.Outlined.Explore, contentDescription = null) },
                    label = { Text(StoreTab.SOURCES.labelDe) }
                )
                NavigationBarItem(
                    selected = state.activeTab == StoreTab.CLOUD_DIAGNOSTICS,
                    onClick = { viewModel.setActiveTab(StoreTab.CLOUD_DIAGNOSTICS) },
                    icon = { Icon(Icons.Outlined.CloudSync, contentDescription = null) },
                    label = { Text(StoreTab.CLOUD_DIAGNOSTICS.labelDe) }
                )
            }
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            AnimatedVisibility(visible = !state.bannerMessage.isNullOrBlank()) {
                Surface(
                    color = StoreCardElevated,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 4.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .clickable { viewModel.dismissBannerMessage() }
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)
                    ) {
                        Text(
                            text = state.bannerMessage.orEmpty(),
                            fontSize = 13.sp,
                            color = StoreTextPrimary,
                            modifier = Modifier.weight(1f)
                        )
                        Icon(
                            imageVector = Icons.Outlined.Clear,
                            contentDescription = "Schließen",
                            tint = StoreTextSecondary,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                }
            }

            when (state.activeTab) {
                StoreTab.CATALOG -> StoreCatalogTab(state = state, viewModel = viewModel)
                StoreTab.UPDATES_HISTORY -> UpdatesAndHistoryTab(state = state, viewModel = viewModel)
                StoreTab.SOURCES -> SourcesDiscoveryTab(state = state, viewModel = viewModel)
                StoreTab.CLOUD_DIAGNOSTICS -> CloudAndDiagnosticsTab(state = state, viewModel = viewModel)
            }
        }
    }

    if (selectedDetailItem != null) {
        AppDetailBottomSheet(
            item = selectedDetailItem,
            onDismiss = { viewModel.openAppDetails(null) },
            onInstallOrUpdate = { forceClassic ->
                viewModel.downloadAndInstallApp(selectedDetailItem.entry.id, forceClassic)
            },
            onCleanReinstallConflict = {
                viewModel.startCleanReinstallForSignatureConflict(selectedDetailItem.entry.id)
            },
            onLaunchApp = { viewModel.launchApp(selectedDetailItem.entry.id) },
            onOpenSystemInfo = { viewModel.openSystemAppInfo(selectedDetailItem.entry.id) },
            onUninstallApp = { viewModel.uninstallApp(selectedDetailItem.entry.id) },
            onRefreshManifest = { viewModel.refreshSingleApp(selectedDetailItem.entry.id) },
            onTogglePin = { viewModel.togglePinApp(selectedDetailItem.entry.id) },
            onRemoveCustomRepo = { viewModel.removeCustomRepository(selectedDetailItem.entry.id) }
        )
    }

    if (state.isAddRepoSheetOpen) {
        AddCustomRepoBottomSheet(
            onDismiss = { viewModel.setAddRepoSheetOpen(false) },
            onAddRepo = { repo, branch, name, pkg, desc, cat ->
                viewModel.addCustomRepository(repo, branch, name, pkg, desc, cat)
            }
        )
    }
}

@Composable
private fun StoreCatalogTab(
    state: StoreUiState,
    viewModel: StoreViewModel
) {
    val filteredApps = remember(state.apps, state.searchQuery, state.selectedFilter) {
        val q = state.searchQuery.trim().lowercase()
        state.apps.filter { item ->
            val matchesQuery = q.isBlank() ||
                item.entry.displayName.lowercase().contains(q) ||
                item.entry.subtitle.lowercase().contains(q) ||
                item.entry.description.lowercase().contains(q) ||
                item.effectivePackageName.lowercase().contains(q) ||
                item.entry.githubRepo.lowercase().contains(q) ||
                (item.remote?.notes?.lowercase()?.contains(q) == true)

            val matchesFilter = when (state.selectedFilter) {
                StoreFilter.ALL -> true
                StoreFilter.UPDATES -> item.isUpdateAvailable
                StoreFilter.INSTALLED -> item.isInstalled
                StoreFilter.NOT_INSTALLED -> !item.isInstalled
                StoreFilter.SMART_HOME -> item.entry.category == AppCategory.SMART_HOME
                StoreFilter.GAMES -> item.entry.category == AppCategory.GAMES
                StoreFilter.SYSTEM_DEV -> item.entry.category == AppCategory.SYSTEM_DEV
            }
            matchesQuery && matchesFilter
        }
    }

    LazyColumn(
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier.fillMaxSize()
    ) {
        if (!state.canInstallUnknownApps) {
            item(key = "perm-warning") {
                UnknownSourcesPermissionBanner(
                    onOpenSettings = { viewModel.openUnknownSourcesPermissionSettings() }
                )
            }
        }

        item(key = "hero-summary") {
            UpdateHeroDashboardCard(
                state = state,
                onUpdateAll = { viewModel.updateAllAvailableApps() },
                onRefreshAll = { viewModel.refreshAllApps(silent = false) }
            )
        }

        item(key = "search-and-filters") {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = state.searchQuery,
                    onValueChange = { viewModel.setSearchQuery(it) },
                    placeholder = { Text("Apps, Paket-ID oder Release Notes durchsuchen...") },
                    leadingIcon = { Icon(Icons.Outlined.Search, contentDescription = null) },
                    trailingIcon = {
                        if (state.searchQuery.isNotBlank()) {
                            IconButton(onClick = { viewModel.setSearchQuery("") }) {
                                Icon(Icons.Outlined.Clear, contentDescription = "Suche leeren")
                            }
                        }
                    },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth()
                )

                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.horizontalScroll(rememberScrollState())
                ) {
                    StoreFilter.entries.forEach { filter ->
                        val countBadge = when (filter) {
                            StoreFilter.ALL -> state.apps.size
                            StoreFilter.UPDATES -> state.updatesAvailableCount
                            StoreFilter.INSTALLED -> state.installedCount
                            StoreFilter.NOT_INSTALLED -> state.apps.count { !it.isInstalled }
                            else -> null
                        }
                        val label = if (countBadge != null) {
                            "${filter.labelDe} ($countBadge)"
                        } else {
                            filter.labelDe
                        }
                        FilterChip(
                            selected = state.selectedFilter == filter,
                            onClick = { viewModel.setSelectedFilter(filter) },
                            label = { Text(label, fontSize = 12.sp) },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = if (filter == StoreFilter.UPDATES && state.updatesAvailableCount > 0) {
                                    StoreUpdateGreen.copy(alpha = 0.25f)
                                } else {
                                    StorePrimaryBlue.copy(alpha = 0.25f)
                                }
                            )
                        )
                    }
                }
            }
        }

        if (filteredApps.isEmpty()) {
            item(key = "empty-state") {
                Card(
                    colors = CardDefaults.cardColors(containerColor = StoreCardDark),
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(28.dp)
                    ) {
                        Text("Keine passenden Apps gefunden", fontWeight = FontWeight.Bold)
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = "Ändere den Filter oder wechsle auf 'Quellen', um GitHub nach neuen CeKay-Apps zu durchsuchen.",
                            fontSize = 12.sp,
                            color = StoreTextSecondary
                        )
                    }
                }
            }
        } else {
            items(filteredApps, key = { it.entry.id }) { item ->
                StoreAppCard(
                    item = item,
                    onClickDetails = { viewModel.openAppDetails(item.entry.id) },
                    onPrimaryInstallOrUpdate = { viewModel.downloadAndInstallApp(item.entry.id) },
                    onCleanReinstallConflict = { viewModel.startCleanReinstallForSignatureConflict(item.entry.id) },
                    onCancelDownload = { viewModel.cancelDownloadOrQueue(item.entry.id) },
                    onLaunchApp = { viewModel.launchApp(item.entry.id) }
                )
            }
        }
    }
}

@Composable
private fun UnknownSourcesPermissionBanner(onOpenSettings: () -> Unit) {
    Card(
        colors = CardDefaults.cardColors(containerColor = Color(0xFF362508)),
        shape = RoundedCornerShape(14.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(14.dp)
        ) {
            Icon(
                imageVector = Icons.Outlined.WarningAmber,
                contentDescription = null,
                tint = StoreWarningAmber,
                modifier = Modifier.size(26.dp)
            )
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "App-Installation einmalig erlauben",
                    fontWeight = FontWeight.Bold,
                    color = StoreWarningAmber,
                    fontSize = 14.sp
                )
                Text(
                    text = "Damit der CeKay AppStore deine Apps direkt aktualisieren kann, erlaube einmalig 'Unbekannte Apps installieren'.",
                    fontSize = 12.sp,
                    color = StoreTextPrimary
                )
            }
            Spacer(Modifier.width(8.dp))
            Button(
                onClick = onOpenSettings,
                colors = ButtonDefaults.buttonColors(containerColor = StoreWarningAmber)
            ) {
                Text("Freigeben", color = Color.Black, fontWeight = FontWeight.Bold, fontSize = 12.sp)
            }
        }
    }
}

@Composable
private fun UpdateHeroDashboardCard(
    state: StoreUiState,
    onUpdateAll: () -> Unit,
    onRefreshAll: () -> Unit
) {
    val hasUpdates = state.updatesAvailableCount > 0
    val gradient = if (hasUpdates) {
        Brush.linearGradient(listOf(Color(0xFF064E3B), Color(0xFF0F2942)))
    } else {
        Brush.linearGradient(listOf(Color(0xFF172554), Color(0xFF0F172A)))
    }

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(gradient)
            .padding(16.dp)
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth()
            ) {
                Icon(
                    imageVector = if (hasUpdates) Icons.Outlined.SystemUpdate else Icons.Outlined.CheckCircle,
                    contentDescription = null,
                    tint = if (hasUpdates) StoreUpdateGreen else StoreAccentCyan,
                    modifier = Modifier.size(30.dp)
                )
                Spacer(Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = if (hasUpdates) {
                            "${state.updatesAvailableCount} Update${if (state.updatesAvailableCount == 1) "" else "s"} bereit!"
                        } else {
                            "Alle installierten Apps aktuell"
                        },
                        fontSize = 18.sp,
                        fontWeight = FontWeight.ExtraBold,
                        color = StoreTextPrimary
                    )
                    Text(
                        text = "Zuletzt geprüft: ${formatTimestampDe(state.lastCheckedTimeMs)} · ETag Live-Check",
                        fontSize = 11.sp,
                        color = StoreTextSecondary
                    )
                }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                if (hasUpdates) {
                    Button(
                        onClick = onUpdateAll,
                        enabled = !state.isBatchUpdating,
                        colors = ButtonDefaults.buttonColors(containerColor = StoreUpdateGreen),
                        modifier = Modifier.weight(1f)
                    ) {
                        Text(
                            text = if (state.isBatchUpdating) {
                                "⏳ Batch-Update läuft (${state.batchRemainingIds.size})..."
                            } else {
                                "🚀 Alle (${state.updatesAvailableCount}) aktualisieren"
                            },
                            color = Color(0xFF022C22),
                            fontWeight = FontWeight.ExtraBold
                        )
                    }
                } else {
                    OutlinedButton(
                        onClick = onRefreshAll,
                        enabled = !state.isRefreshingAll,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Outlined.Refresh, contentDescription = null, modifier = Modifier.size(17.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(if (state.isRefreshingAll) "Prüfe GitHub OTA-Branches..." else "🔄 Jetzt alle auf neue Builds prüfen")
                    }
                }
            }
        }
    }
}

@Composable
private fun StoreAppCard(
    item: StoreAppItemState,
    onClickDetails: () -> Unit,
    onPrimaryInstallOrUpdate: () -> Unit,
    onCleanReinstallConflict: () -> Unit,
    onCancelDownload: () -> Unit,
    onLaunchApp: () -> Unit
) {
    Card(
        colors = CardDefaults.cardColors(containerColor = StoreCardDark),
        shape = RoundedCornerShape(16.dp),
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onClickDetails() }
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth()
            ) {
                AppEmblemBox(item = item, sizeDp = 50)
                Spacer(Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = item.entry.displayName,
                            fontWeight = FontWeight.Bold,
                            fontSize = 16.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false)
                        )
                        if (item.entry.isSelfStore) {
                            Spacer(Modifier.width(6.dp))
                            StatusPill(text = "STORE", bgColor = StorePrimaryBlue.copy(alpha = 0.2f), textColor = StorePrimaryBlue)
                        }
                    }
                    Text(
                        text = item.entry.subtitle.ifBlank { item.entry.githubRepo },
                        fontSize = 12.sp,
                        color = StoreTextSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(Modifier.height(4.dp))
                    VersionBadgesRow(item)
                }
            }

            val notes = item.remote?.notes.orEmpty()
            if (notes.isNotBlank() && (item.isUpdateAvailable || !item.isInstalled)) {
                Text(
                    text = "📝 $notes",
                    fontSize = 12.sp,
                    color = StoreTextSecondary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }

            if (!item.remoteError.isNullOrBlank() && item.remote == null) {
                Text(
                    text = "⚠️ ${item.remoteError}",
                    fontSize = 11.sp,
                    color = StoreWarningAmber,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            // Active operation progress / action bar
            when (val phase = item.installPhase) {
                is DownloadInstallPhase.Queued -> {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("⏳ In Update-Warteschlange...", fontSize = 12.sp, color = StoreAccentCyan)
                        TextButton(onClick = onCancelDownload) { Text("Abbrechen", fontSize = 12.sp) }
                    }
                }
                is DownloadInstallPhase.Downloading -> {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Row(
                            horizontalArrangement = Arrangement.SpaceBetween,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = "Lade APK herunter... ${phase.progressPercent}%",
                                fontSize = 12.sp,
                                color = StoreAccentCyan
                            )
                            Text(
                                text = "${formatByteSize(phase.downloadedBytes)} / ${formatByteSize(phase.totalBytes)}",
                                fontSize = 11.sp,
                                color = StoreTextSecondary
                            )
                        }
                        LinearProgressIndicator(
                            progress = { (phase.progressPercent / 100f).coerceIn(0f, 1f) },
                            color = StoreAccentCyan,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(6.dp)
                                .clip(CircleShape)
                        )
                    }
                }
                is DownloadInstallPhase.Verifying -> {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                        Spacer(Modifier.width(8.dp))
                        Text("Prüfe APK-Archiv & Signatur...", fontSize = 12.sp, color = StoreAccentCyan)
                    }
                }
                is DownloadInstallPhase.AwaitingInstallPermission -> {
                    Text(
                        text = "🔑 Warte auf Freigabe 'Unbekannte Apps installieren' (setzt danach automatisch fort)...",
                        fontSize = 12.sp,
                        color = StoreWarningAmber
                    )
                }
                is DownloadInstallPhase.AwaitingUninstallForMigration -> {
                    Text(
                        text = "🔄 Deinstalliere alte Signatur – neues APK wird danach sofort automatisch installiert...",
                        fontSize = 12.sp,
                        color = StoreWarningAmber
                    )
                }
                is DownloadInstallPhase.SignatureConflict -> {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(Color(0xFF33230A))
                            .padding(10.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = "⚠️ Neuer Cloud-VM Key erkannt: In-Place-Update benötigt 1-Tap Neuinstallation",
                            fontSize = 12.sp,
                            color = StoreWarningAmber,
                            fontWeight = FontWeight.SemiBold
                        )
                        Button(
                            onClick = onCleanReinstallConflict,
                            colors = ButtonDefaults.buttonColors(containerColor = StoreWarningAmber),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text("🔄 Alte Signatur entfernen & sofort installieren", color = Color.Black, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                        }
                    }
                }
                is DownloadInstallPhase.Installing -> {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp, color = StoreUpdateGreen)
                        Spacer(Modifier.width(8.dp))
                        Text("Android Package-Installer aktiv...", fontSize = 12.sp, color = StoreUpdateGreen)
                    }
                }
                is DownloadInstallPhase.Failed -> {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = "❌ ${phase.error}",
                            fontSize = 12.sp,
                            color = StoreErrorRed,
                            maxLines = 2,
                            modifier = Modifier.weight(1f)
                        )
                        TextButton(onClick = onPrimaryInstallOrUpdate) {
                            Text("Erneut", fontSize = 12.sp)
                        }
                    }
                }
                is DownloadInstallPhase.Idle,
                is DownloadInstallPhase.Completed -> {
                    CardActionButtonsRow(
                        item = item,
                        onPrimaryInstallOrUpdate = onPrimaryInstallOrUpdate,
                        onLaunchApp = onLaunchApp,
                        onClickDetails = onClickDetails
                    )
                }
            }
        }
    }
}

@Composable
private fun VersionBadgesRow(item: StoreAppItemState) {
    Row(
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        val inst = item.installed
        val rem = item.remote
        when (item.status) {
            AppUpdateStatus.UPDATE_AVAILABLE -> {
                StatusPill(
                    text = "v${inst?.versionName} (#${inst?.versionCode}) → v${rem?.versionName ?: "?"} (#${rem?.versionCode ?: "?"})",
                    bgColor = StoreUpdateGreen.copy(alpha = 0.2f),
                    textColor = StoreUpdateGreen
                )
            }
            AppUpdateStatus.UP_TO_DATE -> {
                StatusPill(
                    text = "✓ Aktuell v${inst?.versionName} (#${inst?.versionCode})",
                    bgColor = Color(0xFF1E293B),
                    textColor = Color(0xFF93C5FD)
                )
            }
            AppUpdateStatus.NOT_INSTALLED -> {
                StatusPill(
                    text = "Verfügbar v${rem?.versionName ?: "?"} (#${rem?.versionCode ?: "?"}) · ${formatByteSize(rem?.apkSizeBytes ?: 0L)}",
                    bgColor = Color(0xFF1E293B),
                    textColor = StoreTextSecondary
                )
            }
            AppUpdateStatus.INSTALLED_LOCAL_ONLY -> {
                StatusPill(
                    text = "Lokal v${inst?.versionName} (#${inst?.versionCode})",
                    bgColor = Color(0xFF1E293B),
                    textColor = StoreTextSecondary
                )
            }
            AppUpdateStatus.CHECKING -> {
                StatusPill(
                    text = "Prüfe GitHub OTA...",
                    bgColor = Color(0xFF1E293B),
                    textColor = StoreAccentCyan
                )
            }
            AppUpdateStatus.UNAVAILABLE -> {
                StatusPill(
                    text = "Noch kein OTA-Release",
                    bgColor = Color(0xFF1E293B),
                    textColor = StoreTextSecondary
                )
            }
        }
    }
}

@Composable
private fun CardActionButtonsRow(
    item: StoreAppItemState,
    onPrimaryInstallOrUpdate: () -> Unit,
    onLaunchApp: () -> Unit,
    onClickDetails: () -> Unit
) {
    Row(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth()
    ) {
        when (item.status) {
            AppUpdateStatus.UPDATE_AVAILABLE -> {
                Button(
                    onClick = onPrimaryInstallOrUpdate,
                    colors = ButtonDefaults.buttonColors(containerColor = StoreUpdateGreen),
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Text(
                        text = "🚀 Aktualisieren (${formatByteSize(item.remote?.apkSizeBytes ?: 0L)})",
                        color = Color(0xFF022C22),
                        fontWeight = FontWeight.Bold,
                        fontSize = 13.sp
                    )
                }
                if (item.installed?.canLaunch == true && !item.entry.isSelfStore) {
                    OutlinedButton(
                        onClick = onLaunchApp,
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp)
                    ) {
                        Icon(Icons.Outlined.PlayArrow, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Öffnen", fontSize = 12.sp)
                    }
                }
            }
            AppUpdateStatus.NOT_INSTALLED -> {
                Button(
                    onClick = onPrimaryInstallOrUpdate,
                    colors = ButtonDefaults.buttonColors(containerColor = StorePrimaryBlue),
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(Icons.Outlined.Download, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = "Installieren (${formatByteSize(item.remote?.apkSizeBytes ?: 0L)})",
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 13.sp
                    )
                }
            }
            AppUpdateStatus.UP_TO_DATE,
            AppUpdateStatus.INSTALLED_LOCAL_ONLY -> {
                if (item.entry.isSelfStore) {
                    OutlinedButton(
                        onClick = onClickDetails,
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("✨ CeKay AppStore ist aktuell · Details", fontSize = 12.sp)
                    }
                } else if (item.installed?.canLaunch == true) {
                    OutlinedButton(
                        onClick = onLaunchApp,
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.Outlined.PlayArrow, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("App öffnen", fontSize = 13.sp)
                    }
                    TextButton(onClick = onClickDetails) {
                        Text("Details", fontSize = 12.sp)
                    }
                } else {
                    OutlinedButton(
                        onClick = onClickDetails,
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("Widget / System-App · Details", fontSize = 12.sp)
                    }
                }
            }
            else -> {
                OutlinedButton(
                    onClick = onClickDetails,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Details & Diagnose öffnen", fontSize = 12.sp)
                }
            }
        }
    }
}

@Composable
private fun UpdatesAndHistoryTab(
    state: StoreUiState,
    viewModel: StoreViewModel
) {
    val updatableApps = remember(state.apps) { state.apps.filter { it.isUpdateAvailable } }
    val totalCacheBytes = remember(state.cachedApks) { state.cachedApks.sumOf { it.sizeBytes } }

    LazyColumn(
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier.fillMaxSize()
    ) {
        item(key = "updates-header") {
            UpdateHeroDashboardCard(
                state = state,
                onUpdateAll = { viewModel.updateAllAvailableApps() },
                onRefreshAll = { viewModel.refreshAllApps(silent = false) }
            )
        }

        if (updatableApps.isNotEmpty()) {
            item(key = "pending-title") {
                Text(
                    text = "Verfügbare Updates (${updatableApps.size})",
                    fontWeight = FontWeight.Bold,
                    fontSize = 16.sp
                )
            }
            items(updatableApps, key = { "upd-${it.entry.id}" }) { item ->
                StoreAppCard(
                    item = item,
                    onClickDetails = { viewModel.openAppDetails(item.entry.id) },
                    onPrimaryInstallOrUpdate = { viewModel.downloadAndInstallApp(item.entry.id) },
                    onCleanReinstallConflict = { viewModel.startCleanReinstallForSignatureConflict(item.entry.id) },
                    onCancelDownload = { viewModel.cancelDownloadOrQueue(item.entry.id) },
                    onLaunchApp = { viewModel.launchApp(item.entry.id) }
                )
            }
        }

        item(key = "apk-cache-card") {
            Card(
                colors = CardDefaults.cardColors(containerColor = StoreCardDark),
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.padding(14.dp)
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Lokaler OTA-APK-Cache", fontWeight = FontWeight.Bold, fontSize = 14.sp)
                        Text(
                            text = "${state.cachedApks.size} Datei(en) · ${formatByteSize(totalCacheBytes)} belegt",
                            fontSize = 12.sp,
                            color = StoreTextSecondary
                        )
                    }
                    OutlinedButton(
                        onClick = { viewModel.clearLocalApkCache() },
                        enabled = state.cachedApks.isNotEmpty()
                    ) {
                        Icon(Icons.Outlined.DeleteSweep, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Cache leeren", fontSize = 12.sp)
                    }
                }
            }
        }

        item(key = "history-header") {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Outlined.History, contentDescription = null, tint = StoreAccentCyan, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text("Update- & Installations-Verlauf", fontWeight = FontWeight.Bold, fontSize = 16.sp)
            }
        }

        if (state.installHistory.isEmpty()) {
            item(key = "history-empty") {
                Text(
                    text = "Sobald du Apps über den CeKay AppStore installierst oder aktualisierst, erscheint hier die vollständige Versionshistorie.",
                    fontSize = 12.sp,
                    color = StoreTextSecondary
                )
            }
        } else {
            items(state.installHistory, key = { it.id }) { rec ->
                Card(
                    colors = CardDefaults.cardColors(containerColor = StoreCardDark),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.padding(12.dp)
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            val badge = when (rec.action) {
                                InstallActionType.INSTALL -> "Neu installiert"
                                InstallActionType.UPDATE -> "Aktualisiert"
                                InstallActionType.REINSTALL -> "Erneut installiert"
                                InstallActionType.CLEAN_REINSTALL -> "Key-Migration"
                            }
                            Text(
                                text = "${rec.appName} · $badge",
                                fontWeight = FontWeight.SemiBold,
                                fontSize = 14.sp
                            )
                            val versionTransition = if (!rec.fromVersionName.isNullOrBlank()) {
                                "v${rec.fromVersionName} (#${rec.fromVersionCode ?: "?"}) → v${rec.toVersionName} (#${rec.toVersionCode})"
                            } else {
                                "v${rec.toVersionName} (#${rec.toVersionCode})"
                            }
                            Text(
                                text = versionTransition,
                                fontSize = 12.sp,
                                color = StoreUpdateGreen,
                                fontFamily = FontFamily.Monospace
                            )
                            Text(
                                text = "${formatTimestampDe(rec.timestampMs)}${if (rec.syncedToCloud) " · ☁️ Synced" else ""}",
                                fontSize = 11.sp,
                                color = StoreTextSecondary
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SourcesDiscoveryTab(
    state: StoreUiState,
    viewModel: StoreViewModel
) {
    var tokenInput by remember { mutableStateOf("") }

    LazyColumn(
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
        modifier = Modifier.fillMaxSize()
    ) {
        item(key = "auto-discovery-card") {
            Card(
                colors = CardDefaults.cardColors(containerColor = StoreCardDark),
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        text = "🔍 Automatische GitHub-Erkennung (${BuildConfig.GITHUB_OWNER})",
                        fontWeight = FontWeight.Bold,
                        fontSize = 16.sp
                    )
                    Text(
                        text = "Scannt deinen GitHub-Account automatisch nach neuen Android-Projekten mit `ota`-Branch (`ota-manifest.json`) und erkennt Package-ID sowie App-Namen selbstständig.",
                        fontSize = 12.sp,
                        color = StoreTextSecondary
                    )
                    Button(
                        onClick = { viewModel.scanGitHubForNewCekayApps() },
                        enabled = !state.isDiscoveringGitHub,
                        colors = ButtonDefaults.buttonColors(containerColor = StorePrimaryBlue),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        if (state.isDiscoveringGitHub) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(16.dp),
                                strokeWidth = 2.dp,
                                color = Color.White
                            )
                            Spacer(Modifier.width(8.dp))
                            Text("Scanne cekay79 Repositories...")
                        } else {
                            Text("🔍 Jetzt nach neuen CeKay-Apps auf GitHub suchen", fontWeight = FontWeight.Bold)
                        }
                    }

                    if (!state.discoveryStatusMessage.isNullOrBlank()) {
                        Text(
                            text = state.discoveryStatusMessage,
                            fontSize = 12.sp,
                            color = StoreAccentCyan
                        )
                    }
                }
            }
        }

        if (state.discoveredApps.isNotEmpty()) {
            items(state.discoveredApps, key = { it.repoFullName }) { found ->
                Card(
                    colors = CardDefaults.cardColors(containerColor = StoreCardElevated),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(found.detectedDisplayName, fontWeight = FontWeight.Bold, fontSize = 15.sp)
                        Text(
                            text = "${found.repoFullName} · ${found.detectedPackageName.ifBlank { "APK-Auto-Detect" }}",
                            fontSize = 12.sp,
                            fontFamily = FontFamily.Monospace,
                            color = StoreAccentCyan
                        )
                        if (found.description.isNotBlank()) {
                            Text(found.description, fontSize = 12.sp, color = StoreTextSecondary)
                        }
                        Text(
                            text = "OTA bereit: ${found.manifest.title} (${formatByteSize(found.manifest.apkSizeBytes)})",
                            fontSize = 12.sp,
                            color = StoreUpdateGreen
                        )
                        Button(
                            onClick = { viewModel.importDiscoveredApp(found) },
                            colors = ButtonDefaults.buttonColors(containerColor = StoreUpdateGreen),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text("➕ In meinen AppStore übernehmen", color = Color.Black, fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
        }

        item(key = "manual-repo-card") {
            Card(
                colors = CardDefaults.cardColors(containerColor = StoreCardDark),
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text("➕ Eigenes Repository oder Feature-Branch", fontWeight = FontWeight.Bold, fontSize = 15.sp)
                    Text(
                        text = "Verknüpfe zusätzliche Repositories oder experimentelle OTA-Branches manuell mit dem Katalog.",
                        fontSize = 12.sp,
                        color = StoreTextSecondary
                    )
                    OutlinedButton(
                        onClick = { viewModel.setAddRepoSheetOpen(true) },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Outlined.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("GitHub-Repository manuell hinzufügen")
                    }
                }
            }
        }

        item(key = "github-token-card") {
            Card(
                colors = CardDefaults.cardColors(containerColor = StoreCardDark),
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        text = "🔑 Optionaler GitHub Token (Lokal auf dem Gerät)",
                        fontWeight = FontWeight.Bold,
                        fontSize = 15.sp
                    )
                    Text(
                        text = if (state.hasLocalGitHubToken) {
                            "✅ Ein lokaler GitHub-Token ist hinterlegt (5.000 API-Abfragen/h & Zugriff auf private OTA-Repos aktiv). Der Token verlässt dieses Gerät nie."
                        } else {
                            "Für öffentliche CeKay-Repos wird kein Token benötigt (ETag-Caching schont das Rate-Limit automatisch). Nur falls du private GitHub-Repos per OTA verteilen möchtest, kannst du hier lokal einen Fine-Grained Read-Only PAT hinterlegen."
                        },
                        fontSize = 12.sp,
                        color = if (state.hasLocalGitHubToken) StoreUpdateGreen else StoreTextSecondary
                    )
                    OutlinedTextField(
                        value = tokenInput,
                        onValueChange = { tokenInput = it },
                        label = { Text("GitHub Personal Access Token (optional)") },
                        visualTransformation = PasswordVisualTransformation(),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = {
                                viewModel.saveLocalGitHubToken(tokenInput)
                                tokenInput = ""
                            },
                            enabled = tokenInput.isNotBlank(),
                            modifier = Modifier.weight(1f)
                        ) {
                            Text("Lokal speichern")
                        }
                        if (state.hasLocalGitHubToken) {
                            OutlinedButton(
                                onClick = {
                                    viewModel.saveLocalGitHubToken("")
                                    tokenInput = ""
                                }
                            ) {
                                Text("Token löschen")
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun CloudAndDiagnosticsTab(
    state: StoreUiState,
    viewModel: StoreViewModel
) {
    val context = LocalContext.current
    val activity = context as? Activity
    val scope = rememberCoroutineScope()

    val user by RemoteDebugLogger.currentUser.collectAsState()
    val cloudStatus by RemoteDebugLogger.cloudStatus.collectAsState()
    val cloudCount by RemoteDebugLogger.cloudSyncedCount.collectAsState()
    val logs by RemoteDebugLogger.logs.collectAsState()
    var authBusy by remember { mutableStateOf(false) }

    LazyColumn(
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier.fillMaxSize()
    ) {
        item(key = "cloud-auth-card") {
            Card(
                colors = CardDefaults.cardColors(containerColor = StoreCardDark),
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        text = "☁️ Firebase Cloud-Sync (${BuildConfig.FIRESTORE_DB_ID})",
                        fontWeight = FontWeight.Bold,
                        fontSize = 16.sp
                    )
                    Text(
                        text = "Synchronisiert eigene Repo-Quellen, Update-Historie, Geräte-Inventar und Smartphone-Diagnose-Logs isoliert in europe-west1.",
                        fontSize = 12.sp,
                        color = StoreTextSecondary
                    )
                    Text(
                        text = "Status: $cloudStatus ($cloudCount Cloud-Logs)",
                        fontSize = 12.sp,
                        color = if (user != null) StoreUpdateGreen else StoreAccentCyan
                    )

                    if (user == null) {
                        Button(
                            onClick = {
                                if (activity == null || authBusy) return@Button
                                authBusy = true
                                scope.launch {
                                    GoogleAuthHelper.signInWithGoogle(activity)
                                    authBusy = false
                                }
                            },
                            enabled = !authBusy && activity != null,
                            colors = ButtonDefaults.buttonColors(containerColor = StorePrimaryBlue),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(if (authBusy) "Anmeldung läuft..." else "🔐 Mit Google anmelden (1-Tap)")
                        }
                    } else {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = user?.displayName ?: "Angemeldet",
                                    fontWeight = FontWeight.SemiBold,
                                    fontSize = 14.sp
                                )
                                Text(
                                    text = "UID: ${user?.uid?.take(18)}…",
                                    fontSize = 11.sp,
                                    fontFamily = FontFamily.Monospace,
                                    color = StoreTextSecondary
                                )
                            }
                            OutlinedButton(onClick = { GoogleAuthHelper.signOut() }) {
                                Text("Abmelden", fontSize = 12.sp)
                            }
                        }
                    }
                }
            }
        }

        if (state.syncedDevices.isNotEmpty()) {
            item(key = "synced-devices-card") {
                Card(
                    colors = CardDefaults.cardColors(containerColor = StoreCardDark),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text("📱 Synchronisierte Geräte", fontWeight = FontWeight.Bold, fontSize = 14.sp)
                        state.syncedDevices.forEach { dev ->
                            Row(
                                horizontalArrangement = Arrangement.SpaceBetween,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(
                                    text = "${dev.deviceModel} (API ${dev.androidSdk})",
                                    fontSize = 12.sp,
                                    color = StoreTextPrimary
                                )
                                Text(
                                    text = "${dev.installedCount} Apps · ${dev.updatesAvailableCount} Updates",
                                    fontSize = 12.sp,
                                    color = StoreAccentCyan
                                )
                            }
                        }
                    }
                }
            }
        }

        item(key = "logs-toolbar") {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("Diagnose-Konsole (${logs.size})", fontWeight = FontWeight.Bold, fontSize = 15.sp)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    OutlinedButton(
                        onClick = {
                            copyToClipboard(context, "CeKay AppStore Logs", RemoteDebugLogger.formatLogsForClipboard())
                            viewModel.refreshInstalledStatesOnly()
                        },
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp)
                    ) {
                        Icon(Icons.Outlined.ContentCopy, contentDescription = null, modifier = Modifier.size(14.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Kopieren", fontSize = 12.sp)
                    }
                    OutlinedButton(
                        onClick = {
                            scope.launch { RemoteDebugLogger.clearCloudAndLocalLogs() }
                        },
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp)
                    ) {
                        Text("Leeren", fontSize = 12.sp)
                    }
                }
            }
        }

        items(logs, key = { it.id }) { logEntry ->
            val levelColor = when (logEntry.level) {
                LogLevel.INFO -> StoreAccentCyan
                LogLevel.WARN -> StoreWarningAmber
                LogLevel.ERROR, LogLevel.CRASH -> StoreErrorRed
            }
            Card(
                colors = CardDefaults.cardColors(containerColor = StoreCardDark),
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(10.dp)) {
                    Row(
                        horizontalArrangement = Arrangement.SpaceBetween,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = "${logEntry.level} · ${logEntry.tag}",
                            color = levelColor,
                            fontWeight = FontWeight.Bold,
                            fontSize = 11.sp,
                            fontFamily = FontFamily.Monospace
                        )
                        Text(
                            text = "${logEntry.timestampLabel}${if (logEntry.syncedToCloud) " ☁️" else ""}",
                            color = StoreTextSecondary,
                            fontSize = 11.sp,
                            fontFamily = FontFamily.Monospace
                        )
                    }
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = logEntry.message,
                        fontSize = 12.sp,
                        color = StoreTextPrimary,
                        fontFamily = FontFamily.Monospace
                    )
                    if (!logEntry.stackTrace.isNullOrBlank()) {
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = logEntry.stackTrace.take(600),
                            fontSize = 10.sp,
                            color = StoreErrorRed,
                            fontFamily = FontFamily.Monospace
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun StatusPill(
    text: String,
    bgColor: Color,
    textColor: Color
) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(6.dp))
            .background(bgColor)
            .padding(horizontal = 7.dp, vertical = 2.dp)
    ) {
        Text(
            text = text,
            color = textColor,
            fontSize = 11.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}
