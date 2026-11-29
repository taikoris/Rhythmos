package com.taikoris.rhythmos

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun AppUpdatesSheet(updates: AppUpdates, requestNotifications: () -> Unit, close: () -> Unit) {
    val state by updates.state.collectAsStateWithLifecycle()
    val release = state.release
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    ModalBottomSheet(onDismissRequest = close, containerColor = Surface,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.fillMaxWidth().heightIn(max = 640.dp).verticalScroll(rememberScrollState())
            .padding(bottom = 18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Column(Modifier.padding(horizontal = 20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("App updates", style = MaterialTheme.typography.headlineSmall)
                Text("Installed version ${updates.installedVersion}", color = Secondary)
                val progress = state.progress
                val status = when {
                    state.downloading && progress != null -> "Downloading update · ${(progress * 100).toInt()}%"
                    state.downloading -> "Connecting to GitHub…"
                    state.ready -> "${release?.tag} is ready to install"
                    state.checking -> "Checking GitHub for updates…"
                    release != null -> "${release.tag} is available"
                    state.checked && state.problem == null -> "You're up to date"
                    else -> null
                }
                if (status != null) Text(status, style = MaterialTheme.typography.titleMedium)
                if (state.downloading && progress != null) {
                    LinearProgressIndicator(progress = { progress }, modifier = Modifier.fillMaxWidth())
                } else if (state.checking || state.downloading) {
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                }
                state.problem?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (state.ready) {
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
            SettingsSwitch("Auto-download on Wi-Fi", "Save APK updates over unmetered connections.",
                state.autoDownload) { enabled ->
                if (enabled) requestNotifications()
                updates.setAutoDownload(enabled)
            }
            if (release != null) {
                Column(Modifier.padding(horizontal = 20.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (release.notes.isNotBlank()) {
                        Text("What's new", style = MaterialTheme.typography.titleMedium)
                        Text(release.notes.replace(Regex("(?m)^#{1,6} +"), "").replace("**", "").replace("`", "").trim(),
                            color = Secondary, style = MaterialTheme.typography.bodyMedium)
                    }
                    TextButton(onClick = {
                        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("$RELEASES_URL/tag/${release.tag}")))
                    }) { Text("View release on GitHub") }
                }
            }
        }
    }
}
