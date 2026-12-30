package de.cekay.appstore.model

import de.cekay.appstore.BuildConfig

object BuiltInCatalog {

    val defaultApps: List<CatalogAppEntry> = listOf(
        CatalogAppEntry(
            id = "merten-knx-scanner",
            displayName = "Merten KNX Scanner",
            subtitle = "Gerstmayr Residence Controller · KNXnet/IP Discovery & Diagnose",
            description = "Automatische Netzwerk-Erkennung, Raum- und Lichtsteuerung, Thermostat-Reglerdiagnose sowie Live-Bus-Monitor für Merten / Schneider Electric KNXnet/IP-Installationen.",
            packageName = "de.cekay.mertenknx",
            githubRepo = "cekay79/merten-knx-scanner",
            otaBranch = "ota",
            category = AppCategory.SMART_HOME,
            accentHex = "#10B981",
            isBuiltIn = true,
            pinned = true
        ),
        CatalogAppEntry(
            id = "sonos-tv-lockwidget",
            displayName = "Sonos TV LockWidget",
            subtitle = "Sperrbildschirm-Regler, Quick-Settings-Kachel & Hardware-Tasten",
            description = "Direkte Sonos-Soundbar TV-Lautstärkesteuerung im lokalen Netzwerk (UPnP/SOAP) mit One-UI/AOD Lock-Screen-Widgets, Sperrbildschirm-Steuerleiste, Nachtmodus und Sprachverbesserung.",
            packageName = "de.cekay.sonostvwidget",
            githubRepo = "cekay79/sonos-tv-lockwidget",
            otaBranch = "ota",
            category = AppCategory.SMART_HOME,
            accentHex = "#F59E0B",
            isBuiltIn = true,
            pinned = true
        ),
        CatalogAppEntry(
            id = "hoshi-hopper",
            displayName = "NADIR · Hoshi-Hopper",
            subtitle = "2-Daumen Schwerkraft-Tiefenflug mit der Kestrel (LibGDX)",
            description = "Physikbasiertes 2-Daumen-Höhlenflug-Spiel durch vier Sektoren mit LibGDX-Engine, Soundeffekten und Cloud-Fortschritts-Sync.",
            packageName = "de.cekay.hoshihopper",
            githubRepo = "cekay79/hoshi-hopper",
            otaBranch = "ota",
            fallbackReleaseTag = "ota-latest",
            category = AppCategory.GAMES,
            accentHex = "#06B6D4",
            isBuiltIn = true,
            pinned = true
        ),
        CatalogAppEntry(
            id = "android-workflow-demo",
            displayName = "AGY Workflow Demo",
            subtitle = "Antigravity Referenz-App für OTA-Updates & Cloud-Debug-Logs",
            description = "Referenzimplementierung für den Smartphone-First Android-Workflow mit 1-Tap GitHub-OTA-Updater, Google Credential Manager und Firestore Crash-Logger.",
            packageName = "de.cekay.workflowdemo",
            githubRepo = "cekay79/android-workflow-demo",
            otaBranch = "ota",
            category = AppCategory.SYSTEM_DEV,
            accentHex = "#A855F7",
            isBuiltIn = true,
            pinned = false
        ),
        CatalogAppEntry(
            id = "cekay-appstore",
            displayName = "CeKay AppStore",
            subtitle = "Zentraler App-Store & Batch-OTA-Updater (Selbst-Update)",
            description = "Zentrale Verwaltung, Versions- und Signaturprüfung, 1-Tap Batch-Updates, Paket-Installation sowie automatische GitHub-Erkennung für alle Android-Apps von cekay79.",
            packageName = BuildConfig.APPLICATION_ID,
            githubRepo = BuildConfig.GITHUB_REPO,
            otaBranch = BuildConfig.OTA_RELEASE_TAG,
            category = AppCategory.SYSTEM_DEV,
            accentHex = "#3B82F6",
            isBuiltIn = true,
            isSelfStore = true,
            pinned = true
        )
    )

    fun findByPackageName(packageName: String): CatalogAppEntry? {
        return defaultApps.firstOrNull { it.packageName.equals(packageName, ignoreCase = true) }
    }

    fun findByRepo(githubRepo: String): CatalogAppEntry? {
        return defaultApps.firstOrNull { it.githubRepo.equals(githubRepo, ignoreCase = true) }
    }
}
