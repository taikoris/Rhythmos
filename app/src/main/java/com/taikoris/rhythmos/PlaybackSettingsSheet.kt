package com.taikoris.rhythmos

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.SystemUpdate
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun PlaybackSettingsSheet(
    dataSaver: Boolean,
    updateDataSaver: (Boolean) -> Unit,
    wifiDownloads: Boolean,
    updateWifiDownloads: (Boolean) -> Unit,
    openUpdates: () -> Unit,
    close: () -> Unit,
) {
    ModalBottomSheet(onDismissRequest = close, containerColor = Surface) {
        Text(
            "Playback settings",
            Modifier.padding(horizontal = 20.dp),
            style = MaterialTheme.typography.headlineSmall,
        )
        Column(Modifier.padding(top = 12.dp, bottom = 16.dp)) {
            SettingsSwitch("Data Saver", "Uses less data for video and the next songs you play.",
                dataSaver, updateDataSaver)
            SettingsSwitch("Wi-Fi-only downloads", "Waits for an unmetered connection before downloading songs.",
                wifiDownloads, updateWifiDownloads)
            SheetAction(Icons.Outlined.SystemUpdate, "App updates", openUpdates)
        }
    }
}

@Composable
internal fun SettingsSwitch(title: String, description: String, enabled: Boolean, update: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().toggleable(enabled, role = Role.Switch, onValueChange = update)
            .padding(horizontal = 20.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f).padding(end = 16.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            Text(description, color = Secondary, style = MaterialTheme.typography.bodyMedium)
        }
        Switch(checked = enabled, onCheckedChange = null)
    }
}
