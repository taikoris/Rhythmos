package com.taikoris.rhythmos

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.media.projection.MediaProjectionManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.outlined.GraphicEq
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.StarOutline
import androidx.compose.material.icons.outlined.Stop
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner

@Composable
internal fun IdentifyScreen(model: SongRecognition, search: (SongMatch) -> Unit, modifier: Modifier) {
    val context = LocalContext.current
    val links = LocalUriHandler.current
    val owner = LocalLifecycleOwner.current
    var automatic by rememberSaveable { mutableStateOf(false) }
    var settings by rememberSaveable { mutableStateOf(false) }
    var starredOnly by rememberSaveable { mutableStateOf(false) }
    var permissionDenied by rememberSaveable { mutableStateOf(false) }
    var requestingDeviceAudio by rememberSaveable { mutableStateOf(false) }
    val phase = model.phase
    val projectionManager = context.getSystemService(MediaProjectionManager::class.java)
    val projectionConsent = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val data = result.data
        if (result.resultCode == Activity.RESULT_OK && data != null) {
            try {
                IdentifyService.start(context, data)
            } catch (_: RuntimeException) {
                model.showError("Couldn't start device audio capture. Try again.")
            }
        }
    }
    val notificationPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        startAutoIdentify(context, model)
    }
    fun listen(deviceAudio: Boolean) {
        when {
            deviceAudio && projectionManager != null ->
                projectionConsent.launch(projectionManager.createScreenCaptureIntent())
            automatic -> if (Build.VERSION.SDK_INT >= 33 &&
                context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
            ) notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS) else startAutoIdentify(context, model)
            else -> model.listen()
        }
    }
    val microphone = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { allowed ->
        permissionDenied = !allowed
        if (allowed) listen(requestingDeviceAudio)
    }
    fun requestListen(deviceAudio: Boolean) {
        if (context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
            permissionDenied = false
            listen(deviceAudio)
        } else {
            requestingDeviceAudio = deviceAudio
            microphone.launch(Manifest.permission.RECORD_AUDIO)
        }
    }
    DisposableEffect(owner) {
        val observer = LifecycleEventObserver { _, event -> if (event == Lifecycle.Event.ON_STOP) model.stopLocal() }
        owner.lifecycle.addObserver(observer)
        onDispose {
            owner.lifecycle.removeObserver(observer)
            model.stopLocal()
        }
    }
    LazyColumn(modifier, contentPadding = PagePadding, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item { Text("Identify music", style = MaterialTheme.typography.displaySmall) }
        item {
            Column(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(Surface).padding(18.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                    RecognitionProvider.entries.forEachIndexed { index, provider ->
                        SegmentedButton(
                            selected = model.provider == provider,
                            onClick = { model.selectProvider(provider) },
                            enabled = phase == null,
                            shape = SegmentedButtonDefaults.itemShape(index, RecognitionProvider.entries.size),
                        ) { Text(provider.name) }
                    }
                }
                if (model.provider == RecognitionProvider.Shazam) {
                    Text("No API key needed. Shazam receives an audio fingerprint.", color = Secondary,
                        style = MaterialTheme.typography.bodyMedium)
                }
                if (!model.configured) {
                    Text("Set up AudD to identify songs", style = MaterialTheme.typography.titleLarge)
                    Text("Tap Listen to send a short microphone clip to AudD for matching.", color = Secondary)
                    Button(onClick = { settings = true }) { Text("Set up AudD") }
                    TextButton(onClick = { links.openUri("https://audd.io/") }) { Text("Get an AudD token") }
                } else {
                    Box(Modifier.size(126.dp), contentAlignment = Alignment.Center) {
                        if (phase != null) CircularProgressIndicator(Modifier.size(122.dp), color = Amber, strokeWidth = 3.dp)
                        FilledIconButton(
                            onClick = {
                                if (phase != null) model.stop() else requestListen(deviceAudio = false)
                            },
                            modifier = Modifier.size(102.dp),
                        ) {
                            Icon(
                                if (phase == null) Icons.Outlined.GraphicEq else Icons.Outlined.Stop,
                                if (phase == null) "Listen" else "Stop listening", Modifier.size(38.dp),
                            )
                        }
                    }
                    Text(phase ?: "Tap to listen", Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                        style = MaterialTheme.typography.titleLarge)
                    Row(
                        Modifier.fillMaxWidth().toggleable(automatic, enabled = phase == null, role = Role.Switch) { automatic = it }
                            .padding(vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f).padding(end = 12.dp)) {
                            Text("Auto Identify", style = MaterialTheme.typography.titleMedium)
                            Text("Listen in the background until you tap Stop.", color = Secondary,
                                style = MaterialTheme.typography.bodySmall)
                        }
                        Switch(automatic, onCheckedChange = null, enabled = phase == null)
                    }
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (Build.VERSION.SDK_INT >= 29 && projectionManager != null) {
                            TextButton(onClick = { requestListen(deviceAudio = true) }, enabled = phase == null) {
                                Text("Identify device audio")
                            }
                        }
                        if (model.provider == RecognitionProvider.AudD) {
                            TextButton(onClick = { settings = true }, enabled = phase == null) { Text("AudD settings") }
                        }
                    }
                }
                if (permissionDenied) Text("Allow microphone access to listen.", color = MaterialTheme.colorScheme.error)
                model.status?.let { Text(it, Modifier.semantics { liveRegion = LiveRegionMode.Polite }, color = Secondary) }
            }
        }
        if (model.pending) {
            item {
                Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Surface).padding(16.dp)) {
                    Text("Saved clip", style = MaterialTheme.typography.titleMedium)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = model::retryPending, enabled = phase == null && model.configured) { Text("Retry match") }
                        TextButton(onClick = model::discardPending, enabled = phase == null) { Text("Delete clip") }
                    }
                }
            }
        }
        if (model.history.isNotEmpty()) {
            item {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text("Identified songs", style = MaterialTheme.typography.headlineSmall)
                    FilterChip(starredOnly, { starredOnly = !starredOnly }, { Text("Starred") })
                }
            }
            items(model.history.filter { !starredOnly || it.starred }, key = SongMatch::id) { song ->
                Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Surface).padding(14.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(song.title, style = MaterialTheme.typography.titleMedium)
                            Text(song.artist, color = Secondary)
                            if (song.album.isNotEmpty()) Text(song.album, color = Secondary, style = MaterialTheme.typography.bodySmall)
                        }
                        IconButton(onClick = { model.toggleStar(song.id) }) {
                            Icon(if (song.starred) Icons.Filled.Star else Icons.Outlined.StarOutline,
                                if (song.starred) "Unstar ${song.title}" else "Star ${song.title}", tint = Amber)
                        }
                        IconButton(onClick = {
                            val text = listOfNotNull("${song.title} · ${song.artist}", song.link).joinToString("\n")
                            val intent = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text)
                            context.startActivity(Intent.createChooser(intent, "Share song"))
                        }) { Icon(Icons.Outlined.Share, "Share ${song.title}") }
                    }
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        TextButton(onClick = { search(song) }) { Text("Search in Rhythmos") }
                        if (song.link != null) TextButton(onClick = { links.openUri(song.link) }) { Text("Open song link") }
                        TextButton(onClick = { model.remove(song.id) }) { Text("Remove") }
                    }
                }
            }
        }
    }
    if (settings) {
        var token by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { settings = false },
            title = { Text("AudD token") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("AudD receives 10-second audio clips. If the connection fails, Rhythmos saves the latest clip on this device for retry.")
                    OutlinedTextField(
                        token, { token = it.take(256) }, singleLine = true, label = { Text("API token") },
                        visualTransformation = PasswordVisualTransformation(),
                    )
                    if (model.configured) TextButton(onClick = { model.saveToken(""); settings = false }) { Text("Remove token") }
                }
            },
            confirmButton = { TextButton(enabled = token.isNotBlank(), onClick = { model.saveToken(token); settings = false }) { Text("Save token") } },
            dismissButton = { TextButton(onClick = { settings = false }) { Text("Cancel") } },
        )
    }
}

private fun startAutoIdentify(context: android.content.Context, model: SongRecognition) {
    try {
        IdentifyService.start(context)
    } catch (_: RuntimeException) {
        model.showError("Couldn't start Auto Identify. Open this screen and try again.")
    }
}
