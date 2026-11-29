@file:androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)

package com.taikoris.rhythmos

import android.view.LayoutInflater
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.media3.ui.PlayerView
import kotlinx.coroutines.delay

@Composable
internal fun VideoSurface(track: Track, model: MusicViewModel, modifier: Modifier) {
    val app = LocalContext.current.applicationContext as RhythmosApp
    val phase by LocalLifecycleOwner.current.lifecycle.currentStateFlow.collectAsState()
    val visible = phase.isAtLeast(Lifecycle.State.STARTED)
    val audio = model.audioPlayer
    val dataSaver = model.dataSaver
    var video by remember { mutableStateOf<VideoPlayback?>(null) }
    DisposableEffect(track.id, audio, visible, dataSaver) {
        val session = if (visible && audio != null) VideoPlayback(app, audio, track) else null
        video = session
        onDispose {
            video = null
            session?.release()
        }
    }
    LaunchedEffect(video) {
        val session = video ?: return@LaunchedEffect
        while (true) {
            session.update()
            delay(200)
        }
    }
    val session = video
    val status = session?.status ?: VideoStatus.AudioPriority
    Box(modifier.background(Surface), contentAlignment = Alignment.BottomCenter) {
        if (session != null) {
            AndroidView(
                factory = { context ->
                    LayoutInflater.from(context).inflate(R.layout.rhythmos_video, null) as PlayerView
                },
                modifier = Modifier.fillMaxSize(),
                onRelease = { it.player = null },
                update = { view ->
                    if (view.player != session.player) view.player = session.player
                },
            )
        }
        if (status != VideoStatus.Visible) {
            Artwork(track, Modifier.matchParentSize())
            Row(
                Modifier.fillMaxWidth().background(Color.Black.copy(alpha = .82f)).padding(10.dp),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (status == VideoStatus.Unavailable) {
                    TextButton(onClick = { session?.retry() }) { Text("Retry video") }
                } else {
                    CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                    val label = if (status == VideoStatus.AudioPriority) {
                        "Buffering audio first"
                    } else "Syncing video"
                    Text(label, Modifier.padding(start = 8.dp), style = MaterialTheme.typography.bodySmall)
                }
            }
        }
    }
}
