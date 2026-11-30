package com.taikoris.rhythmos

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.Headphones
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.outlined.Radio
import androidx.compose.material.icons.outlined.SystemUpdate
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.RadioButton
import androidx.compose.material3.TextButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle

internal enum class SettingsPage { Main, Updates, About, ThirdPartyCredits }

@Composable
internal fun SettingsScreen(model: MusicViewModel, open: (SettingsPage) -> Unit, modifier: Modifier) {
    val updates by model.appUpdates.state.collectAsStateWithLifecycle()
    var qualityOpen by rememberSaveable { mutableStateOf(false) }
    SettingsLayout("Settings", modifier) {
        SettingsSection("Playback") {
            SettingsLink(Icons.Outlined.Headphones, "Audio quality", model.audioQuality.label) { qualityOpen = true }
            SettingsDivider()
            SettingsSwitch(
                Icons.Outlined.Radio, "Autoplay related songs", "Keep listening after the last song in your queue.",
                model.autoplay, model::updateAutoplay,
            )
        }
        SettingsSection("Downloads") {
            SettingsSwitch(
                Icons.Outlined.Download, "Wi-Fi-only downloads", "Download songs on unmetered connections.",
                model.wifiDownloads, model::updateWifiDownloads,
            )
        }
        SettingsSection("Rhythmos") {
            val detail = when {
                updates.ready -> "${updates.release?.tag.orEmpty()} is ready to install"
                updates.release != null -> "${updates.release?.tag.orEmpty()} is available"
                else -> "Installed version ${model.appUpdates.installedVersion}"
            }
            SettingsLink(Icons.Outlined.SystemUpdate, "App updates", detail) { open(SettingsPage.Updates) }
            SettingsDivider()
            SettingsLink(Icons.Outlined.Info, "About", "Version, credits, and project links") { open(SettingsPage.About) }
        }
    }
    if (qualityOpen) {
        AlertDialog(
            onDismissRequest = { qualityOpen = false },
            title = { Text("Audio quality") },
            text = {
                Column {
                    AudioQuality.entries.forEach { quality ->
                        Row(Modifier.fillMaxWidth().heightIn(min = 56.dp).clickable {
                            model.updateAudioQuality(quality)
                            qualityOpen = false
                        }, verticalAlignment = Alignment.CenterVertically) {
                            RadioButton(selected = model.audioQuality == quality, onClick = null)
                            Column(Modifier.padding(start = 12.dp, top = 8.dp, bottom = 8.dp)) {
                                Text(quality.label, style = MaterialTheme.typography.titleMedium)
                                Text(quality.detail, color = Secondary, style = MaterialTheme.typography.bodySmall)
                            }
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { qualityOpen = false }) { Text("Done") } },
        )
    }
}

@Composable
internal fun SettingsLayout(
    title: String,
    modifier: Modifier,
    back: (() -> Unit)? = null,
    backLabel: String = "Back to Settings",
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(modifier.fillMaxSize()) {
        Row(
            Modifier.fillMaxWidth().heightIn(min = 72.dp)
                .padding(start = if (back != null) 12.dp else 22.dp, end = 22.dp, top = 8.dp, bottom = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (back != null) {
                IconButton(onClick = back) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, backLabel) }
            }
            Text(title, Modifier.semantics { heading() }, style = MaterialTheme.typography.displaySmall)
        }
        HorizontalDivider(color = Outline.copy(alpha = .2f))
        Column(
            Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 22.dp, vertical = 20.dp),
            verticalArrangement = Arrangement.spacedBy(22.dp), content = content,
        )
    }
}

@Composable
internal fun SettingsSection(title: String, content: @Composable ColumnScope.() -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(title, Modifier.semantics { heading() }, color = Secondary, style = MaterialTheme.typography.labelLarge)
        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Surface), content = content)
    }
}

@Composable
internal fun SettingsSwitch(icon: ImageVector, title: String, description: String, checked: Boolean, update: (Boolean) -> Unit) {
    SettingsRow(icon, title, description,
        Modifier.toggleable(value = checked, role = Role.Switch, onValueChange = update)) {
        Switch(checked = checked, onCheckedChange = null)
    }
}

@Composable
internal fun SettingsLink(icon: ImageVector, title: String, description: String? = null, external: Boolean = false, open: () -> Unit) {
    SettingsRow(icon, title, description, Modifier.clickable(role = Role.Button, onClick = open)) {
        val cue = if (external) Icons.AutoMirrored.Outlined.OpenInNew else Icons.AutoMirrored.Outlined.KeyboardArrowRight
        Icon(cue, contentDescription = null, tint = Secondary, modifier = Modifier.size(20.dp))
    }
}

@Composable
internal fun SettingsRow(
    icon: ImageVector,
    title: String,
    description: String?,
    modifier: Modifier = Modifier,
    trailing: @Composable () -> Unit = {},
) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 64.dp).then(modifier).padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Icon(icon, contentDescription = null, tint = Amber, modifier = Modifier.size(22.dp))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            if (description != null) Text(description, color = Secondary, style = MaterialTheme.typography.bodyMedium)
        }
        trailing()
    }
}

@Composable
internal fun SettingsDivider() = HorizontalDivider(Modifier.padding(start = 52.dp), color = Outline.copy(alpha = .2f))
