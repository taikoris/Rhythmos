package com.taikoris.rhythmos

import androidx.compose.foundation.Image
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
import androidx.compose.material.icons.outlined.BugReport
import androidx.compose.material.icons.outlined.Code
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.Headphones
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.OpenInNew
import androidx.compose.material.icons.outlined.Radio
import androidx.compose.material.icons.outlined.SystemUpdate
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle

internal enum class SettingsPage { Main, Updates, About }

@Composable
internal fun SettingsScreen(model: MusicViewModel, open: (SettingsPage) -> Unit, modifier: Modifier) {
    val updates by model.appUpdates.state.collectAsStateWithLifecycle()
    SettingsLayout("Settings", modifier) {
        SettingsSection("Playback") {
            SettingsRow(
                Icons.Outlined.Headphones, "Streaming quality",
                if (model.dataSaver) "Data Saver is on" else "Automatic quality follows your connection.",
            )
            SettingsDivider()
            SettingsSwitch(
                Icons.Outlined.Tune, "Data Saver", "Use smaller streams to reduce mobile data and buffering.",
                model.dataSaver, model::updateDataSaver,
            )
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
            SettingsLink(Icons.Outlined.Info, "About", "Version, source code, and issue reports") { open(SettingsPage.About) }
        }
    }
}

@Composable
internal fun AboutScreen(version: String, close: () -> Unit, modifier: Modifier) {
    val uri = LocalUriHandler.current
    val repo = RELEASES_URL.removeSuffix("/releases")
    SettingsLayout("About", modifier, close) {
        Row(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(Surface).padding(20.dp),
            horizontalArrangement = Arrangement.spacedBy(16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Image(
                painterResource(R.drawable.ic_rhythmos), contentDescription = null,
                modifier = Modifier.size(64.dp).clip(RoundedCornerShape(16.dp)),
            )
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("Rhythmos", style = MaterialTheme.typography.headlineSmall)
                Text("Version $version", color = Amber, style = MaterialTheme.typography.labelLarge)
            }
        }
        SettingsSection("Project") {
            SettingsLink(Icons.Outlined.Code, "Source code", "View Rhythmos on GitHub", external = true) { uri.openUri(repo) }
            SettingsDivider()
            SettingsLink(Icons.Outlined.History, "Release history", external = true) { uri.openUri(RELEASES_URL) }
            SettingsDivider()
            SettingsLink(Icons.Outlined.BugReport, "Report an issue", external = true) { uri.openUri("$repo/issues") }
        }
    }
}

@Composable
internal fun SettingsLayout(title: String, modifier: Modifier, back: (() -> Unit)? = null, content: @Composable ColumnScope.() -> Unit) {
    Column(modifier.fillMaxSize()) {
        Row(
            Modifier.fillMaxWidth().heightIn(min = 72.dp)
                .padding(start = if (back != null) 12.dp else 22.dp, end = 22.dp, top = 8.dp, bottom = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (back != null) {
                IconButton(onClick = back) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, "Back to Settings") }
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
private fun SettingsLink(icon: ImageVector, title: String, description: String? = null, external: Boolean = false, open: () -> Unit) {
    SettingsRow(icon, title, description, Modifier.clickable(role = Role.Button, onClick = open)) {
        val cue = if (external) Icons.Outlined.OpenInNew else Icons.AutoMirrored.Outlined.KeyboardArrowRight
        Icon(cue, contentDescription = null, tint = Secondary, modifier = Modifier.size(20.dp))
    }
}

@Composable
private fun SettingsRow(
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
private fun SettingsDivider() = HorizontalDivider(Modifier.padding(start = 52.dp), color = Outline.copy(alpha = .2f))
