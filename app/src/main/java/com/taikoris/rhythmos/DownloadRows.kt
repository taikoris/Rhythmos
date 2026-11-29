@file:androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)

package com.taikoris.rhythmos

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.outlined.MoreHoriz
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.media3.exoplayer.offline.Download
import kotlin.math.ceil

@Composable
internal fun DownloadRow(
    item: OfflineTrack,
    wifiOnly: Boolean,
    onPlay: () -> Unit,
    onActions: () -> Unit,
    pause: () -> Unit,
    resume: () -> Unit,
    retry: () -> Unit,
) {
    if (item.state == Download.STATE_COMPLETED) {
        TrackRow(item.track, onPlay, onActions, detail = "Available offline · ${item.track.artist}", isDownloaded = true)
        return
    }
    val track = item.track
    Row(Modifier.fillMaxWidth().padding(vertical = 9.dp), verticalAlignment = Alignment.CenterVertically) {
        Row(
            Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Artwork(track, Modifier.size(52.dp).clip(RoundedCornerShape(8.dp)))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(track.title, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(downloadStatus(item, wifiOnly), color = Secondary, style = MaterialTheme.typography.bodySmall)
                if (item.percent in 0..100 && item.state in setOf(Download.STATE_DOWNLOADING, Download.STATE_STOPPED)) {
                    LinearProgressIndicator(
                        progress = { item.percent / 100f },
                        modifier = Modifier.fillMaxWidth().padding(top = 2.dp),
                    )
                }
                if (item.state == Download.STATE_DOWNLOADING && item.bytes > 0 && item.totalBytes > 0) {
                    Text("${fileSize(item.bytes)} / ${fileSize(item.totalBytes)}", color = Secondary,
                        style = MaterialTheme.typography.bodySmall)
                }
            }
        }
        when (item.state) {
            Download.STATE_DOWNLOADING, Download.STATE_QUEUED -> IconButton(onClick = pause) {
                Icon(Icons.Filled.Pause, "Pause download for ${track.title}", tint = Amber)
            }
            Download.STATE_STOPPED -> IconButton(onClick = resume) {
                Icon(Icons.Filled.PlayArrow, "Resume download for ${track.title}", tint = Amber)
            }
            Download.STATE_FAILED -> IconButton(onClick = retry) {
                Icon(Icons.Outlined.Refresh, "Retry download for ${track.title}", tint = Amber)
            }
        }
        IconButton(onClick = onActions) { Icon(Icons.Outlined.MoreHoriz, "Options for ${track.title}", tint = Secondary) }
    }
}

private fun downloadStatus(item: OfflineTrack, wifiOnly: Boolean): String = when (item.state) {
    Download.STATE_DOWNLOADING -> when {
        item.percent >= 100 -> "Saving to Downloads"
        item.bytesPerSecond > 0 -> {
            val speed = "${fileSize(item.bytesPerSecond)}/s"
            if (item.totalBytes > item.bytes) {
                val seconds = ceil((item.totalBytes - item.bytes).toDouble() / item.bytesPerSecond).toLong()
                "$speed · ${remainingTime(seconds)} left"
            } else speed
        }
        item.bytes > 0 -> "Waiting for data · Estimating time"
        else -> "Connecting…"
    }
    Download.STATE_FAILED -> "Download failed or file missing"
    Download.STATE_REMOVING -> "Removing"
    Download.STATE_STOPPED -> "Paused"
    Download.STATE_QUEUED -> when {
        !item.waitingForNetwork -> "Queued"
        wifiOnly -> "Waiting for Wi-Fi"
        else -> "Waiting for connection"
    }
    else -> "Preparing download"
}

private fun fileSize(bytes: Long): String = when {
    bytes >= 1_000_000 -> "%.1f MB".format(bytes / 1_000_000.0)
    bytes >= 1_000 -> "%.1f KB".format(bytes / 1_000.0)
    else -> "$bytes B"
}

private fun remainingTime(seconds: Long): String = when {
    seconds >= 3600 -> "${seconds / 3600}h ${seconds % 3600 / 60}m"
    seconds >= 60 -> "${seconds / 60}m ${seconds % 60}s"
    else -> "${seconds}s"
}
