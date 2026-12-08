package io.loopyluci.keyforge.update

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun UpdateCard(
    repo: String,
    appLabel: String = "KeyForge",
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var mode by remember { mutableStateOf(UpdatePrefs.mode(context)) }
    var info by remember { mutableStateOf<UpdateInfo?>(null) }
    var checking by remember { mutableStateOf(false) }
    var downloading by remember { mutableStateOf(false) }
    var progress by remember { mutableFloatStateOf(0f) }
    var status by remember { mutableStateOf<String?>(null) }
    var error by remember { mutableStateOf<String?>(null) }

    val currentCode = UpdateManager.currentVersionCode(context)
    val currentName = UpdateManager.currentVersionName(context)

    suspend fun runCheck() {
        checking = true; error = null
        try {
            info = withContext(Dispatchers.IO) { UpdateManager.check(context, repo) }
        } catch (e: Exception) {
            error = e.message ?: "Check failed"
        } finally { checking = false }
    }

    suspend fun runDownload(autoInstall: Boolean) {
        val target = info ?: return
        downloading = true; progress = 0f; status = "Downloading…"
        try {
            val file = UpdateManager.download(context, target) { p ->
                progress = p
                UpdateNotifications.progress(context, "Downloading ${target.versionName}", (p * 100).toInt())
            }
            UpdatePrefs.setDownloadedVersionCode(context, target.versionCode)
            UpdatePrefs.setDownloadedApkName(context, file.name)
            status = "Downloaded ${target.versionName}"
            if (autoInstall) {
                if (!UpdateActions.canInstall(context)) {
                    status = "Allow installs from unknown sources to finish"
                    UpdateActions.openUnknownSources(context)
                } else {
                    val ok = UpdateActions.install(context, file)
                    status = if (ok) "Installing ${target.versionName}…" else "Could not start installer"
                }
            }
            UpdateNotifications.complete(context, target, installed = false)
        } catch (e: Exception) {
            error = e.message ?: "Download failed"
            UpdateNotifications.error(context, e.message ?: "Download failed")
        } finally {
            downloading = false
            UpdateNotifications.progress(context, "", 0)
        }
    }

    // Check on open if auto mode and stale.
    LaunchedEffect(Unit) {
        UpdateNotifications.ensure(context)
        val m = UpdatePrefs.mode(context)
        if (m != UpdateMode.MANUAL && System.currentTimeMillis() - UpdatePrefs.lastCheck(context) > 6 * 60 * 60 * 1000) {
            info = withContext(Dispatchers.IO) { UpdateManager.check(context, repo) }
            UpdatePrefs.setLastCheck(context, System.currentTimeMillis())
            val i = info
            if (i != null) {
                when (m) {
                    UpdateMode.AUTO_DOWNLOAD -> runDownload(false)
                    UpdateMode.AUTO_INSTALL -> runDownload(true)
                    UpdateMode.MANUAL -> {}
                }
            }
        }
    }

    Card {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("$appLabel updates", style = MaterialTheme.typography.titleMedium)
            Text(
                "Current version: $currentName (code $currentCode)",
                style = MaterialTheme.typography.bodyMedium
            )

            Text("Update mode", style = MaterialTheme.typography.labelLarge)
            ModeRow(UpdateMode.MANUAL, "Manual — check and install when I choose", mode) { mode = it; UpdatePrefs.setMode(context, it) }
            ModeRow(UpdateMode.AUTO_DOWNLOAD, "Automatic downloads", mode) { mode = it; UpdatePrefs.setMode(context, it) }
            ModeRow(UpdateMode.AUTO_INSTALL, "Automatic downloads and installs", mode) { mode = it; UpdatePrefs.setMode(context, it) }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = { scope.launch { runCheck() } }, enabled = !checking) {
                    Text(if (checking) "Checking…" else "Check for updates")
                }
                OutlinedButton(
                    onClick = {
                        val i = info
                        if (i != null) scope.launch { runDownload(false) } else scope.launch { runCheck() }
                    },
                    enabled = !downloading
                ) {
                    Text(if (downloading) "Downloading…" else "Download & install")
                }
            }

            if (downloading) {
                LinearProgressIndicator(progress = { progress }, modifier = Modifier.fillMaxWidth())
                Text("${(progress * 100).toInt()}%", style = MaterialTheme.typography.bodySmall)
            }
            status?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
            error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }

            info?.let { i ->
                Text("New version available: ${i.versionName} (code ${i.versionCode})",
                    style = MaterialTheme.typography.bodyMedium)
                if (i.notes.isNotBlank()) {
                    Text(i.notes.take(600), style = MaterialTheme.typography.bodySmall)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = {
                        val f = UpdateManager.apkFile(context, i)
                        UpdateActions.shareApk(context, f)
                    }) { Text("Share APK") }
                }
            }

            if (!UpdateActions.canInstall(context)) {
                Text("Installing updates requires allowing installs from unknown sources for this app.",
                    style = MaterialTheme.typography.bodySmall)
                TextButton(onClick = { UpdateActions.openUnknownSources(context) }) { Text("Open settings") }
            }
            TextButton(onClick = { UpdateActions.shareInstalledApk(context) }) { Text("Share installed APK") }
        }
    }
}

@Composable
private fun ModeRow(mode: UpdateMode, label: String, selected: UpdateMode, onSelect: (UpdateMode) -> Unit) {
    Row(
        Modifier.fillMaxWidth(),
        verticalAlignment = androidx.compose.ui.Alignment.CenterVertically
    ) {
        RadioButton(selected = (selected == mode), onClick = { onSelect(mode) })
        Text(label, modifier = Modifier.padding(start = 8.dp))
    }
}