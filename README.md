# CeKay AppStore (`de.cekay.appstore`)

Zentraler nativer Android AppStore (Kotlin 2.0 + Jetpack Compose Material 3) zum **1-Tap Installieren, Prüfen und zentralen Aktualisieren** aller Android-Apps von `cekay79`.

## 🚀 Direkt-Download (Smartphone 1-Tap OTA)

- **Aktuelles signiertes Release-APK**: [`https://github.com/cekay79/cekay-appstore/raw/ota/cekay-appstore.apk`](https://github.com/cekay79/cekay-appstore/raw/ota/cekay-appstore.apk)
- **Live OTA-Manifest**: [`https://github.com/cekay79/cekay-appstore/raw/ota/ota-manifest.json`](https://github.com/cekay79/cekay-appstore/raw/ota/ota-manifest.json)

---

## ✨ Features

1. **Vorkonfigurierter CeKay-Katalog + Selbst-Update**:
   - **Merten KNX Scanner** (`de.cekay.mertenknx` · `cekay79/merten-knx-scanner`)
   - **Sonos TV LockWidget** (`de.cekay.sonostvwidget` · `cekay79/sonos-tv-lockwidget`)
   - **NADIR · Hoshi-Hopper** (`de.cekay.hoshihopper` · `cekay79/hoshi-hopper`)
   - **AGY Workflow Demo** (`de.cekay.workflowdemo` · `cekay79/android-workflow-demo`)
   - **CeKay AppStore** (`de.cekay.appstore` · `cekay79/cekay-appstore` — aktualisiert sich selbst, bei Batch-Updates automatisch als letzter Schritt!)
2. **1-Tap Batch-Updater („🚀 Alle aktualisieren")**:
   - Lädt und installiert alle verfügbaren App-Updates nacheinander über eine verwaltete Warteschlange.
   - Nutzt die native Android `PackageInstaller`-Session-API (ab Android 12+ mit `USER_ACTION_NOT_REQUIRED` für stille Updates von Apps, die über den CeKay AppStore installiert wurden) plus `FileProvider`-Fallback.
3. **Automatische Signatur-Konflikt-Erkennung (Cloud-VM Key-Rotation)**:
   - Vergleicht vor der Installation den SHA-256-Zertifikats-Fingerprint der installierten App mit dem neuen APK.
   - Wurde eine App in einer neuen Cloud-VM mit neuem Keystore signiert, bietet der AppStore einen **1-Tap Migrations-Assistenten** (alte Signatur deinstallieren → bereits geladenes APK sofort automatisch installieren).
4. **Rate-Limit-sichere ETag-Prüfung & Automatische GitHub-Erkennung**:
   - Nutzt `If-None-Match` ETag-Caching auf der GitHub Contents API (`304 Not Modified` verbraucht kein API-Kontingent und hat 0 Sekunden CDN-Verzögerung) mit automatischem Fallback auf `raw.githubusercontent.com` und GitHub Releases (`ota-latest`).
   - Erkennt neue `cekay79`-Repositories mit `ota`-Branch automatisch auf GitHub und liest `applicationId` sowie `app_name` selbstständig aus.
5. **Isolierter Firebase Cloud-Sync & Diagnose-Kanal (`cekay-appstore-db`)**:
   - 1-Tap Google Sign-In über Android Credential Manager (mit Web-OAuth-Fallback).
   - Synchronisiert eigene Repo-Quellen, Update-Historie, Geräte-Inventar und Crash-/Debug-Logs isoliert in die Firestore Enterprise Datenbank `cekay-appstore-db` (`europe-west1`).

---

## 🛠️ Build & OTA-Release Workflow

```bash
# Unit-Tests + R8-geschrumpftes Release-APK bauen
./gradlew testDebugUnitTest assembleRelease --console=plain

# Auf den 1-Commit-Orphan-Branch 'ota' veröffentlichen
python3 scripts/publish-ota.py "Release Notes"

# Remote Smartphone-Logs aus cekay-appstore-db lesen
python3 scripts/read-cloud-logs.py
```
