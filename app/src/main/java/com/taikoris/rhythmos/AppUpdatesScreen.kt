package com.taikoris.rhythmos

import android.content.Intent
import android.text.format.DateUtils
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.SystemUpdate
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.launch

@Composable
internal fun UpdateAvailableDialog(
    release: AppRelease,
    installedVersion: String,
    ready: Boolean,
    dismiss: () -> Unit,
    openUpdates: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = dismiss,
        icon = { Icon(Icons.Outlined.SystemUpdate, contentDescription = null, tint = Amber) },
        title = { Text(if (ready) "Update ready to install" else "New update available") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("Rhythmos ${release.tag}", style = MaterialTheme.typography.titleMedium)
                Text("Installed version $installedVersion", color = Secondary)
            }
        },
        confirmButton = { Button(onClick = openUpdates) { Text("View update") } },
        dismissButton = { TextButton(onClick = dismiss) { Text("Later") } },
    )
}

@Composable
internal fun AppUpdatesScreen(updates: AppUpdates, requestNotifications: () -> Unit, close: () -> Unit, modifier: Modifier) {
    val state by updates.state.collectAsStateWithLifecycle()
    val release = state.release
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val uri = LocalUriHandler.current
    LaunchedEffect(updates) { updates.check() }

    SettingsLayout("App updates", modifier, close) {
        Column(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(Surface).padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text("Installed version ${updates.installedVersion}", color = Amber, style = MaterialTheme.typography.labelLarge)
            val progress = state.progress
            val status = when {
                state.downloading && progress != null -> "Downloading update · ${(progress * 100).toInt()}%"
                state.downloading -> "Connecting to GitHub…"
                state.checking -> "Checking GitHub for updates…"
                state.ready && release != null -> "${release.tag} is ready to install"
                release != null -> "${release.tag} is available"
                state.problem != null -> "Update check unavailable"
                state.checkedAt > 0 -> "You're up to date"
                else -> "Check for a new version"
            }
            Text(status, style = MaterialTheme.typography.headlineSmall)
            if (state.downloading && progress != null) {
                LinearProgressIndicator(progress = { progress }, modifier = Modifier.fillMaxWidth())
            } else if (state.checking || state.downloading) {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            }
            if (state.checkedAt > 0L) {
                val checked = DateUtils.formatDateTime(context, state.checkedAt, DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_SHOW_TIME)
                Text("Last checked $checked", color = Secondary, style = MaterialTheme.typography.bodySmall)
            }
            state.problem?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (state.ready && release != null) {
                    Button(onClick = { context.startActivity(Intent(context, UpdateInstallerActivity::class.java)) }) {
                        Text("Install update")
                    }
                } else if (release != null && !state.downloading) {
                    Button(onClick = {
                        requestNotifications()
                        updates.downloadManually()
                    }) { Text("Download update") }
                }
                TextButton(enabled = !state.checking, onClick = { scope.launch { updates.check(force = true) } }) {
                    Text("Check for updates")
                }
            }
        }
        SettingsSection("Automatic downloads") {
            SettingsSwitch(
                Icons.Outlined.SystemUpdate, "Auto-download on Wi-Fi",
                "Save updates on unmetered connections. Android asks before installing.",
                state.autoDownload,
            ) { enabled ->
                if (enabled) requestNotifications()
                updates.setAutoDownload(enabled)
            }
        }
        if (release != null) {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                if (release.notes.isNotBlank()) {
                    Text("What's new", style = MaterialTheme.typography.titleMedium)
                    Text(
                        release.notes.replace(Regex("(?m)^#{1,6} +"), "").replace("**", "").replace("`", "").trim(),
                        color = Secondary, style = MaterialTheme.typography.bodyMedium,
                    )
                }
                TextButton(onClick = { uri.openUri(release.releaseUrl) }) { Text("View release on GitHub") }
            }
        }
    }
}
