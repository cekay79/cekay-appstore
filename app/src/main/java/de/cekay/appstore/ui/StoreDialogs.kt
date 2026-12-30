package de.cekay.appstore.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.OpenInBrowser
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.PushPin
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Security
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import de.cekay.appstore.model.AppCategory
import de.cekay.appstore.model.DownloadInstallPhase
import de.cekay.appstore.model.StoreAppItemState
import de.cekay.appstore.model.formatByteSize
import de.cekay.appstore.model.shortSha256Fingerprint
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun AppDetailBottomSheet(
    item: StoreAppItemState,
    onDismiss: () -> Unit,
    onInstallOrUpdate: (forceClassic: Boolean) -> Unit,
    onCleanReinstallConflict: () -> Unit,
    onLaunchApp: () -> Unit,
    onOpenSystemInfo: () -> Unit,
    onUninstallApp: () -> Unit,
    onRefreshManifest: () -> Unit,
    onTogglePin: () -> Unit,
    onRemoveCustomRepo: () -> Unit
) {
    val context = LocalContext.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val accent = parseAccentColor(item.entry.accentHex)

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = StoreSurfaceDark,
        contentColor = StoreTextPrimary
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .navigationBarsPadding()
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth()
            ) {
                AppEmblemBox(item = item, sizeDp = 56)
                Spacer(Modifier.width(14.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = item.entry.displayName,
                        fontSize = 19.sp,
                        fontWeight = FontWeight.Bold,
                        color = StoreTextPrimary
                    )
                    Text(
                        text = item.effectivePackageName.ifBlank { "Paket-ID wird beim Download erkannt" },
                        fontSize = 12.sp,
                        fontFamily = FontFamily.Monospace,
                        color = StoreTextSecondary
                    )
                    Text(
                        text = "${item.entry.category.labelDe} · ${item.entry.githubRepo}",
                        fontSize = 12.sp,
                        color = accent
                    )
                }
                IconButton(onClick = onTogglePin) {
                    Icon(
                        imageVector = Icons.Outlined.PushPin,
                        contentDescription = "Anpinnen",
                        tint = if (item.entry.pinned) StoreWarningAmber else StoreTextSecondary
                    )
                }
                IconButton(onClick = onRefreshManifest) {
                    Icon(
                        imageVector = Icons.Outlined.Refresh,
                        contentDescription = "OTA neu prüfen",
                        tint = StoreTextSecondary
                    )
                }
            }

            if (item.entry.description.isNotBlank()) {
                Text(
                    text = item.entry.description,
                    fontSize = 13.sp,
                    color = StoreTextSecondary,
                    lineHeight = 19.sp
                )
            }

            // Primary Action Row
            Row(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                val primaryLabel = when {
                    item.isUpdateAvailable -> "🚀 Update installieren (v${item.remote?.versionName ?: "?"})"
                    !item.isInstalled && item.remote != null ->
                        "⬇️ Installieren (${formatByteSize(item.remote.apkSizeBytes)})"
                    item.remote != null -> "🔁 Build erneut installieren"
                    else -> "🔄 Auf OTA-Build prüfen"
                }
                Button(
                    onClick = {
                        if (item.remote != null) {
                            onInstallOrUpdate(false)
                        } else {
                            onRefreshManifest()
                        }
                    },
                    modifier = Modifier.weight(1f),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (item.isUpdateAvailable) StoreUpdateGreen else StorePrimaryBlue
                    )
                ) {
                    Text(primaryLabel, fontWeight = FontWeight.SemiBold)
                }

                if (item.isInstalled && item.installed?.canLaunch == true && !item.entry.isSelfStore) {
                    OutlinedButton(onClick = onLaunchApp) {
                        Icon(Icons.Outlined.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Öffnen")
                    }
                }
            }

            // Signature Conflict Card inside sheet if active
            val phase = item.installPhase
            if (phase is DownloadInstallPhase.SignatureConflict) {
                Card(
                    colors = CardDefaults.cardColors(containerColor = Color(0xFF33230A)),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = "⚠️ Signatur-Wechsel erkannt (neuer Cloud-VM Signing-Key)",
                            fontWeight = FontWeight.Bold,
                            color = StoreWarningAmber,
                            fontSize = 14.sp
                        )
                        Text(
                            text = "Installiert: ${shortSha256Fingerprint(phase.installedSha256)}\n" +
                                "Neues APK:  ${shortSha256Fingerprint(phase.apkSha256)}\n" +
                                "Tippe unten: Die alte Signatur wird deinstalliert und das bereits geladene APK sofort automatisch installiert.",
                            fontSize = 12.sp,
                            color = StoreTextPrimary,
                            fontFamily = FontFamily.Monospace
                        )
                        Button(
                            onClick = onCleanReinstallConflict,
                            colors = ButtonDefaults.buttonColors(containerColor = StoreWarningAmber),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text("🔄 Alte Version deinstallieren & sofort neu installieren", color = Color.Black, fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }

            // Release Notes Card
            val remote = item.remote
            if (remote != null) {
                Card(
                    colors = CardDefaults.cardColors(containerColor = StoreCardDark),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Row(
                            horizontalArrangement = Arrangement.SpaceBetween,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = "OTA Release · ${remote.title}",
                                fontWeight = FontWeight.Bold,
                                fontSize = 14.sp,
                                color = StoreTextPrimary
                            )
                            Text(
                                text = formatByteSize(remote.apkSizeBytes),
                                fontSize = 12.sp,
                                color = StoreAccentCyan
                            )
                        }
                        if (remote.publishedAt.isNotBlank()) {
                            Text(
                                text = "Veröffentlicht: ${remote.publishedAt} (${remote.fetchedVia})",
                                fontSize = 11.sp,
                                color = StoreTextSecondary
                            )
                        }
                        if (remote.notes.isNotBlank()) {
                            Spacer(Modifier.height(2.dp))
                            Text(
                                text = remote.notes,
                                fontSize = 13.sp,
                                color = StoreTextPrimary,
                                lineHeight = 19.sp
                            )
                        }
                    }
                }
            }

            // Technical Package & Certificate Inspector
            Card(
                colors = CardDefaults.cardColors(containerColor = StoreCardDark),
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            Icons.Outlined.Security,
                            contentDescription = null,
                            tint = StoreAccentCyan,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = "Paket- & Signatur-Diagnose",
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 14.sp
                        )
                    }

                    val inst = item.installed
                    MetadataRow(
                        label = "Installiert",
                        value = if (inst != null) {
                            "v${inst.versionName} (Build #${inst.versionCode})"
                        } else {
                            "Nicht auf diesem Gerät installiert"
                        }
                    )
                    MetadataRow(
                        label = "GitHub OTA",
                        value = if (remote != null) {
                            "v${remote.versionName ?: "?"} (Build #${remote.versionCode ?: "?"})"
                        } else {
                            item.remoteError ?: "Noch kein Manifest geladen"
                        }
                    )
                    if (inst != null) {
                        MetadataRow(
                            label = "Zertifikat (SHA-256)",
                            value = shortSha256Fingerprint(inst.certSha256)
                        )
                        MetadataRow(
                            label = "Zuletzt aktualisiert",
                            value = formatTimestampDe(inst.lastUpdateTimeMs)
                        )
                        MetadataRow(
                            label = "Installationsquelle",
                            value = when (inst.installerPackageName) {
                                context.packageName -> "CeKay AppStore (Auto-Update fähig)"
                                null -> "Manuelles APK / System-Installer"
                                else -> inst.installerPackageName
                            }
                        )
                    }
                }
            }

            HorizontalDivider(color = Color(0xFF243049))

            // Utility action chips
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                OutlinedButton(
                    onClick = {
                        copyToClipboard(context, "Paket-ID", item.effectivePackageName)
                    }
                ) {
                    Icon(Icons.Outlined.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Paket-ID kopieren", fontSize = 12.sp)
                }

                OutlinedButton(
                    onClick = {
                        val url = "https://github.com/${item.entry.githubRepo}"
                        runCatching {
                            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
                        }
                    }
                ) {
                    Icon(Icons.Outlined.OpenInBrowser, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("GitHub Repo", fontSize = 12.sp)
                }

                if (item.remote != null) {
                    OutlinedButton(onClick = { onInstallOrUpdate(true) }) {
                        Icon(Icons.Outlined.Download, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Klassischer APK-Installer", fontSize = 12.sp)
                    }
                }

                if (item.isInstalled) {
                    OutlinedButton(onClick = onOpenSystemInfo) {
                        Icon(Icons.Outlined.Info, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Android App-Info", fontSize = 12.sp)
                    }
                    if (!item.entry.isSelfStore) {
                        OutlinedButton(
                            onClick = onUninstallApp,
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = StoreErrorRed)
                        ) {
                            Icon(Icons.Outlined.DeleteOutline, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Deinstallieren", fontSize = 12.sp)
                        }
                    }
                }

                if (!item.entry.isBuiltIn) {
                    TextButton(
                        onClick = onRemoveCustomRepo,
                        colors = ButtonDefaults.textButtonColors(contentColor = StoreErrorRed)
                    ) {
                        Text("Quelle aus Katalog entfernen", fontSize = 12.sp)
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun AddCustomRepoBottomSheet(
    onDismiss: () -> Unit,
    onAddRepo: (
        githubRepo: String,
        otaBranch: String,
        displayName: String,
        packageName: String,
        description: String,
        category: AppCategory
    ) -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var githubRepo by remember { mutableStateOf("cekay79/") }
    var otaBranch by remember { mutableStateOf("ota") }
    var displayName by remember { mutableStateOf("") }
    var packageName by remember { mutableStateOf("") }
    var description by remember { mutableStateOf("") }
    var selectedCategory by remember { mutableStateOf(AppCategory.TOOLS) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = StoreSurfaceDark,
        contentColor = StoreTextPrimary
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .navigationBarsPadding()
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                text = "➕ GitHub-App-Quelle hinzufügen",
                fontSize = 19.sp,
                fontWeight = FontWeight.Bold
            )
            Text(
                text = "Füge ein beliebiges Android-Repository mit `ota-manifest.json` oder GitHub-Releases hinzu. Paketname und App-Titel werden automatisch erkannt, falls leer gelassen.",
                fontSize = 12.sp,
                color = StoreTextSecondary
            )

            OutlinedTextField(
                value = githubRepo,
                onValueChange = { githubRepo = it },
                label = { Text("GitHub Repository (owner/repo)") },
                placeholder = { Text("cekay79/meine-neue-app") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )

            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = otaBranch,
                    onValueChange = { otaBranch = it },
                    label = { Text("OTA-Branch / Tag") },
                    singleLine = true,
                    modifier = Modifier.weight(0.45f)
                )
                OutlinedTextField(
                    value = packageName,
                    onValueChange = { packageName = it },
                    label = { Text("Package-ID (optional)") },
                    placeholder = { Text("de.cekay.app") },
                    singleLine = true,
                    modifier = Modifier.weight(0.55f)
                )
            }

            OutlinedTextField(
                value = displayName,
                onValueChange = { displayName = it },
                label = { Text("Anzeigename (optional)") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )

            OutlinedTextField(
                value = description,
                onValueChange = { description = it },
                label = { Text("Kurzbeschreibung (optional)") },
                maxLines = 3,
                modifier = Modifier.fillMaxWidth()
            )

            Text("Kategorie", fontSize = 12.sp, color = StoreTextSecondary)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                AppCategory.entries.forEach { cat ->
                    FilterChip(
                        selected = selectedCategory == cat,
                        onClick = { selectedCategory = cat },
                        label = { Text(cat.labelDe) }
                    )
                }
            }

            Spacer(Modifier.height(4.dp))
            Button(
                onClick = {
                    onAddRepo(
                        githubRepo,
                        otaBranch,
                        displayName,
                        packageName,
                        description,
                        selectedCategory
                    )
                },
                enabled = githubRepo.trim().contains('/') && githubRepo.trim().substringAfter('/').isNotBlank(),
                modifier = Modifier.fillMaxWidth(),
                colors = ButtonDefaults.buttonColors(containerColor = StorePrimaryBlue)
            ) {
                Text("Quelle prüfen & zum Store hinzufügen", fontWeight = FontWeight.Bold)
            }
        }
    }
}

@Composable
fun AppEmblemBox(item: StoreAppItemState, sizeDp: Int = 50) {
    val accent = parseAccentColor(item.entry.accentHex)
    val iconBitmap = item.installed?.iconBitmap

    if (iconBitmap != null) {
        androidx.compose.foundation.Image(
            bitmap = iconBitmap,
            contentDescription = item.entry.displayName,
            modifier = Modifier
                .size(sizeDp.dp)
                .clip(RoundedCornerShape(14.dp))
        )
    } else {
        val initials = remember(item.entry.displayName) {
            item.entry.displayName
                .split(Regex("[\\s·-]+"))
                .filter { it.isNotBlank() }
                .take(2)
                .joinToString("") { it.first().uppercase() }
                .ifBlank { "CK" }
        }
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .size(sizeDp.dp)
                .clip(RoundedCornerShape(14.dp))
                .background(accent.copy(alpha = 0.22f))
        ) {
            Text(
                text = initials,
                color = accent,
                fontWeight = FontWeight.ExtraBold,
                fontSize = (sizeDp * 0.36f).sp
            )
        }
    }
}

@Composable
private fun MetadataRow(label: String, value: String) {
    Row(
        horizontalArrangement = Arrangement.SpaceBetween,
        modifier = Modifier.fillMaxWidth()
    ) {
        Text(
            text = label,
            fontSize = 12.sp,
            color = StoreTextSecondary,
            modifier = Modifier.weight(0.42f)
        )
        Text(
            text = value,
            fontSize = 12.sp,
            color = StoreTextPrimary,
            fontFamily = FontFamily.Monospace,
            modifier = Modifier.weight(0.58f)
        )
    }
}

internal fun formatTimestampDe(epochMs: Long): String {
    if (epochMs <= 0L) return "Noch nie"
    return SimpleDateFormat("dd.MM.yyyy HH:mm", Locale.GERMANY).format(Date(epochMs))
}

internal fun copyToClipboard(context: Context, label: String, text: String) {
    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return
    cm.setPrimaryClip(ClipData.newPlainText(label, text))
}
