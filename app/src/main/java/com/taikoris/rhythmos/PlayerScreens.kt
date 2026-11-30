@file:androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)

package com.taikoris.rhythmos

import android.os.SystemClock
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material.icons.outlined.Headphones
import androidx.compose.material.icons.outlined.Lyrics
import androidx.compose.material.icons.outlined.MoreHoriz
import androidx.compose.material.icons.automirrored.outlined.PlaylistPlay
import androidx.compose.material.icons.automirrored.outlined.PlaylistAdd
import androidx.compose.material.icons.automirrored.outlined.QueueMusic
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Radio
import androidx.compose.material.icons.outlined.Repeat
import androidx.compose.material.icons.outlined.RepeatOne
import androidx.compose.material.icons.outlined.SkipNext
import androidx.compose.material.icons.outlined.SkipPrevious
import androidx.compose.material.icons.outlined.Shuffle
import androidx.compose.material.icons.outlined.Timer
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.outlined.Videocam
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.media3.common.Player
import androidx.media3.exoplayer.offline.Download
import kotlinx.coroutines.delay

@Composable
internal fun MiniPlayer(
    track: Track,
    model: MusicViewModel,
    open: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val playback = model.playback
    var progress by remember(track.id) { mutableFloatStateOf(0f) }
    LaunchedEffect(track.id, playback.playing, playback.buffering, model.positionRevision) {
        do {
            val duration = model.duration()
            progress = if (duration > 0) (model.position().toFloat() / duration).coerceIn(0f, 1f) else 0f
            if (!playback.playing && !playback.buffering) break
            delay(450)
        } while (true)
    }
    Column(modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Raised)) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                Modifier.weight(1f).heightIn(min = 60.dp)
                    .clickable(onClickLabel = "Open Now Playing", role = Role.Button, onClick = open)
                    .padding(6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Artwork(track, Modifier.size(43.dp).clip(RoundedCornerShape(7.dp)))
                Column(Modifier.weight(1f)) {
                    Text(track.title, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(
                        playback.error ?: track.artist,
                        style = MaterialTheme.typography.bodySmall,
                        color = if (playback.error == null) Secondary else MaterialTheme.colorScheme.error,
                        maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            IconButton(onClick = model::toggle) {
                if (playback.buffering) {
                    CircularProgressIndicator(
                        Modifier.size(20.dp).semantics { contentDescription = "Buffering audio. Tap to pause" },
                        strokeWidth = 2.dp,
                    )
                } else {
                    Icon(playbackIcon(playback), playbackLabel(playback), tint = Amber)
                }
            }
        }
        LinearProgressIndicator(
            progress = { progress },
            modifier = Modifier.fillMaxWidth().height(2.dp),
            color = Amber,
            trackColor = Outline.copy(alpha = .23f),
            gapSize = 0.dp,
            drawStopIndicator = {},
        )
    }
}

@Composable
internal fun NowPlaying(
    track: Track,
    model: MusicViewModel,
    close: () -> Unit,
    queue: () -> Unit,
    timer: () -> Unit,
    lyrics: () -> Unit,
    actions: () -> Unit,
    modifier: Modifier,
) {
    Column(
        modifier.background(Brush.verticalGradient(listOf(Raised, Background), endY = 850f))
            .padding(horizontal = 20.dp),
    ) {
        val watching = model.watchingVideo && track.localUri == null
        val artworkAspect = if (watching) 16f / 9f else 1f
        Row(
            modifier = Modifier.fillMaxWidth().padding(top = 6.dp, bottom = 6.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = close) { Icon(Icons.Outlined.ExpandMore, "Close Now Playing") }
            Text(
                "Now playing", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium,
                textAlign = TextAlign.Center, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            Row {
                IconButton(onClick = timer) {
                    val active = model.sleepDeadline > 0
                    Icon(
                        Icons.Outlined.Timer, if (active) "Sleep timer active" else "Sleep timer",
                        tint = if (active) Amber else Secondary,
                    )
                }
                IconButton(onClick = actions) { Icon(Icons.Outlined.MoreHoriz, "Options for ${track.title}") }
            }
        }
        if (track.localUri == null) {
            SingleChoiceSegmentedButtonRow(
                Modifier.align(Alignment.CenterHorizontally).widthIn(max = 320.dp)
                    .fillMaxWidth().padding(bottom = 12.dp),
            ) {
                for (index in 0..1) {
                    val video = index == 1
                    SegmentedButton(
                        shape = SegmentedButtonDefaults.itemShape(index, 2),
                        onClick = { model.selectVideo(video) },
                        selected = watching == video,
                        icon = { Icon(if (video) Icons.Outlined.Videocam else Icons.Outlined.Headphones, null) },
                        colors = SegmentedButtonDefaults.colors(
                            activeContainerColor = Amber, activeContentColor = OnAmber,
                            activeBorderColor = Amber, inactiveContainerColor = Surface,
                            inactiveContentColor = Ink, inactiveBorderColor = Outline.copy(alpha = .56f),
                        ),
                    ) { Text(if (video) "Video" else "Audio") }
                }
            }
        }
        BoxWithConstraints(Modifier.weight(1f)) {
            if (maxWidth >= 540.dp && maxHeight < 500.dp) {
                Row(
                    Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(bottom = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(24.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    PlaybackArtwork(
                        track, model,
                        Modifier.weight(0.8f).aspectRatio(artworkAspect).clip(RoundedCornerShape(20.dp)),
                    )
                    PlayingControls(track, model, queue, lyrics, Modifier.weight(1f))
                }
            } else {
                Column(
                    Modifier.fillMaxWidth().verticalScroll(rememberScrollState())
                        .padding(top = 8.dp, bottom = 16.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    PlaybackArtwork(
                        track, model,
                        Modifier.widthIn(max = if (watching) 640.dp else 380.dp)
                            .fillMaxWidth().aspectRatio(artworkAspect)
                            .clip(RoundedCornerShape(20.dp)),
                    )
                    Spacer(Modifier.height(16.dp))
                    PlayingControls(track, model, queue, lyrics, Modifier.widthIn(max = 460.dp).fillMaxWidth())
                }
            }
        }
    }
}

@Composable
private fun PlaybackArtwork(track: Track, model: MusicViewModel, modifier: Modifier) {
    if (model.watchingVideo && track.localUri == null && model.playback.error == null) {
        VideoSurface(track, model, modifier)
    } else {
        Artwork(track, modifier)
    }
}

@Composable
private fun PlayingControls(
    track: Track,
    model: MusicViewModel,
    queue: () -> Unit,
    lyrics: () -> Unit,
    modifier: Modifier,
) {
    val playback = model.playback
    val favorite = model.favorites.any { it.id == track.id }
    var position by remember(track.id) { mutableLongStateOf(model.position()) }
    var duration by remember(track.id) { mutableLongStateOf(model.duration()) }
    var seeking by remember(track.id) { mutableStateOf(false) }
    var seekFraction by remember(track.id) { mutableFloatStateOf(0f) }
    LaunchedEffect(track.id, playback.playing, playback.buffering, model.positionRevision) {
        do {
            position = model.position()
            duration = model.duration()
            if (!playback.playing && !playback.buffering) break
            delay(320)
        } while (true)
    }
    val progress = if (duration > 0) (position.toFloat() / duration).coerceIn(0f, 1f) else 0f
    Column(modifier) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(track.title, style = MaterialTheme.typography.headlineSmall, maxLines = 3, overflow = TextOverflow.Ellipsis)
                Text(track.artist, style = MaterialTheme.typography.bodyLarge, color = Secondary,
                    maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
            IconButton(onClick = { model.toggleFavorite(track) }) {
                Icon(
                    if (favorite) Icons.Filled.Favorite else Icons.Outlined.FavoriteBorder,
                    if (favorite) "Remove from liked" else "Add to liked",
                    tint = if (favorite) Amber else Secondary,
                )
            }
        }
        playback.error?.let {
            Text(it, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(top = 8.dp))
        }
        Slider(
            value = if (seeking) seekFraction else progress,
            onValueChange = { seeking = true; seekFraction = it },
            onValueChangeFinished = {
                val target = (seekFraction * duration).toLong()
                model.seekTo(target)
                position = target
                seeking = false
            },
            enabled = duration > 0,
            modifier = Modifier.fillMaxWidth().semantics { contentDescription = "Playback position" },
            colors = SliderDefaults.colors(
                thumbColor = Amber,
                activeTrackColor = Amber,
                inactiveTrackColor = Outline.copy(alpha = .33f),
            ),
        )
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(timeLabel(if (seeking) (seekFraction * duration).toLong() else position), style = MaterialTheme.typography.bodySmall, color = Secondary)
            Text(timeLabel(duration), style = MaterialTheme.typography.bodySmall, color = Secondary)
        }
        Spacer(Modifier.height(6.dp))
        Row(
            Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val repeatMode = when (playback.repeat) {
                Player.REPEAT_MODE_ALL -> "Repeat all"
                Player.REPEAT_MODE_ONE -> "Repeat one"
                else -> "Repeat off"
            }
            IconButton(onClick = model::cycleRepeat) {
                Icon(
                    if (playback.repeat == Player.REPEAT_MODE_ONE) Icons.Outlined.RepeatOne else Icons.Outlined.Repeat,
                    repeatMode, tint = if (playback.repeat == Player.REPEAT_MODE_OFF) Secondary else Amber,
                )
            }
            IconButton(onClick = model::previous, enabled = playback.canGoBack) {
                Icon(Icons.Outlined.SkipPrevious, "Previous song", Modifier.size(29.dp))
            }
            FilledIconButton(
                onClick = model::toggle, modifier = Modifier.size(62.dp),
                colors = IconButtonDefaults.filledIconButtonColors(containerColor = Amber, contentColor = OnAmber),
            ) {
                if (playback.buffering) {
                    CircularProgressIndicator(
                        Modifier.size(27.dp).semantics { contentDescription = "Buffering. Tap to pause" },
                        color = OnAmber, strokeWidth = 2.dp,
                    )
                } else {
                    Icon(playbackIcon(playback), playbackLabel(playback), Modifier.size(34.dp))
                }
            }
            IconButton(onClick = model::next, enabled = playback.canGoForward) {
                Icon(Icons.Outlined.SkipNext, "Next song", Modifier.size(29.dp))
            }
            IconButton(onClick = queue) { Icon(Icons.AutoMirrored.Outlined.QueueMusic, "Play queue", tint = Secondary) }
        }
        TextButton(onClick = lyrics, modifier = Modifier.align(Alignment.CenterHorizontally).heightIn(min = 48.dp)) {
            Icon(Icons.Outlined.Lyrics, contentDescription = null, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(8.dp))
            Text("Lyrics")
        }
    }
}

private fun playbackIcon(state: Playback) = when {
    state.error != null -> Icons.Outlined.Refresh
    state.playing -> Icons.Filled.Pause
    else -> Icons.Filled.PlayArrow
}

private fun playbackLabel(state: Playback) = when {
    state.error != null -> "Retry playback"
    state.playing -> "Pause"
    else -> "Play"
}

internal fun timeLabel(milliseconds: Long): String {
    val seconds = milliseconds / 1_000
    return "${seconds / 60}:${(seconds % 60).toString().padStart(2, '0')}"
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun TrackActions(
    track: Track,
    favorite: Boolean,
    download: OfflineTrack?,
    close: () -> Unit,
    onFavorite: () -> Unit,
    onPlayNext: () -> Unit,
    onAddToQueue: () -> Unit,
    onWatch: (() -> Unit)?,
    onSettings: (() -> Unit)?,
    onAddToPlaylist: () -> Unit,
    onRemoveFromPlaylist: (() -> Unit)?,
    onDownload: () -> Unit,
    onPauseDownload: () -> Unit,
    onResumeDownload: () -> Unit,
    onPublishDownload: () -> Unit,
    onRadio: (() -> Unit)?,
    onRemove: () -> Unit,
) {
    ModalBottomSheet(
        onDismissRequest = close,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = Surface,
    ) {
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(bottom = 12.dp),
        ) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Artwork(track, Modifier.size(50.dp).clip(RoundedCornerShape(7.dp)))
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(track.title, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Text(track.artist, color = Secondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            if (track.localUri == null) {
                when (download?.state) {
                    null -> SheetAction(Icons.Outlined.Download, if (track.isVideo) "Download audio" else "Download") {
                        close()
                        onDownload()
                    }
                    Download.STATE_FAILED -> SheetAction(Icons.Outlined.Refresh, "Retry download") { close(); onDownload() }
                    Download.STATE_COMPLETED -> {
                        if (!download.published) {
                            SheetAction(Icons.Outlined.Download, "Save to Downloads") { close(); onPublishDownload() }
                        }
                        SheetAction(Icons.Outlined.DeleteOutline, "Remove download") { close(); onRemove() }
                    }
                    Download.STATE_REMOVING -> Text(
                        "Removing download", color = Secondary, modifier = Modifier.padding(20.dp),
                    )
                    else -> {
                        if (download.state == Download.STATE_STOPPED) {
                            SheetAction(Icons.Filled.PlayArrow, "Resume download") { close(); onResumeDownload() }
                        } else {
                            SheetAction(Icons.Filled.Pause, "Pause download") { close(); onPauseDownload() }
                        }
                        SheetAction(Icons.Outlined.DeleteOutline, "Cancel download") { close(); onRemove() }
                    }
                }
            }
            SheetAction(Icons.AutoMirrored.Outlined.PlaylistPlay, "Play next") { close(); onPlayNext() }
            SheetAction(Icons.AutoMirrored.Outlined.QueueMusic, "Add to queue") { close(); onAddToQueue() }
            if (onRadio != null) SheetAction(Icons.Outlined.Radio, "Start song radio") { close(); onRadio() }
            if (onWatch != null) {
                SheetAction(Icons.Outlined.Videocam, "Watch video") { close(); onWatch() }
            }
            if (onSettings != null) {
                SheetAction(Icons.Outlined.Tune, "Playback settings") { close(); onSettings() }
            }
            SheetAction(
                if (favorite) Icons.Filled.Favorite else Icons.Outlined.FavoriteBorder,
                if (favorite) "Remove from liked" else "Add to liked",
            ) { close(); onFavorite() }
            SheetAction(Icons.AutoMirrored.Outlined.PlaylistAdd, "Add to playlist") { close(); onAddToPlaylist() }
            if (onRemoveFromPlaylist != null) {
                SheetAction(Icons.Outlined.DeleteOutline, "Remove from playlist") { close(); onRemoveFromPlaylist() }
            }
        }
    }
}

@Composable
internal fun SheetAction(icon: ImageVector, label: String, onClick: () -> Unit) {
    ListItem(
        headlineContent = { Text(label) },
        leadingContent = { Icon(icon, contentDescription = null, tint = Amber) },
        modifier = Modifier.clickable(role = Role.Button, onClick = onClick),
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun QueueSheet(
    playback: Playback,
    close: () -> Unit,
    shuffle: () -> Unit,
    remove: (Int, String) -> Unit,
    select: (Int) -> Unit,
) {
    ModalBottomSheet(onDismissRequest = close, containerColor = Surface) {
        LazyColumn(Modifier.fillMaxWidth().heightIn(max = 440.dp)) {
            item {
                Text("Play queue", Modifier.padding(start = 20.dp, end = 20.dp, bottom = 12.dp),
                    style = MaterialTheme.typography.headlineSmall)
            }
            if (playback.queue.size - playback.queueIndex > 2) {
                item { SheetAction(Icons.Outlined.Shuffle, "Shuffle upcoming songs", shuffle) }
            }
            itemsIndexed(playback.queue, key = { index, track -> "$index-${track.id}" }) { index, track ->
                ListItem(
                    headlineContent = { Text(track.title, maxLines = 2, overflow = TextOverflow.Ellipsis) },
                    supportingContent = { Text(if (index == playback.queueIndex) "Now playing" else track.artist) },
                    leadingContent = { Artwork(track, Modifier.size(45.dp).clip(RoundedCornerShape(7.dp))) },
                    trailingContent = if (index > playback.queueIndex) {
                        {
                            IconButton(onClick = { remove(index, track.id) }) {
                                Icon(Icons.Outlined.DeleteOutline, "Remove ${track.title} from queue")
                            }
                        }
                    } else null,
                    modifier = Modifier.clickable(onClickLabel = "Play", role = Role.Button, onClick = { select(index) }),
                    colors = ListItemDefaults.colors(
                        containerColor = if (index == playback.queueIndex) Raised else Color.Transparent,
                    ),
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun SleepTimerSheet(deadline: Long, close: () -> Unit, start: (Int) -> Unit, cancel: () -> Unit) {
    var input by rememberSaveable { mutableStateOf("30") }
    val minutes = input.toIntOrNull()
    var remaining by remember(deadline) { mutableLongStateOf(deadline - SystemClock.elapsedRealtime()) }
    LaunchedEffect(deadline) {
        while (remaining > 0) {
            delay(minOf(1_000, remaining))
            remaining = deadline - SystemClock.elapsedRealtime()
        }
    }
    ModalBottomSheet(onDismissRequest = close, containerColor = Surface) {
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(start = 20.dp, end = 20.dp, bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text("Sleep timer", style = MaterialTheme.typography.headlineSmall)
            Text(
                if (remaining > 0) "Pauses in ${timeLabel(remaining + 999)}"
                else "Automatically pause playback after a set time.",
                color = Secondary,
            )
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                for (preset in listOf(15, 30, 60)) {
                    FilterChip(minutes == preset, { input = preset.toString() }, { Text("$preset min") })
                }
            }
            OutlinedTextField(
                value = input,
                onValueChange = { if (it.length <= 3 && it.all(Char::isDigit)) input = it },
                modifier = Modifier.fillMaxWidth(),
                label = { Text("Minutes") },
                supportingText = { Text("1 to 180 minutes") },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                singleLine = true,
            )
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    enabled = minutes != null && minutes in 1..180,
                    onClick = {
                        if (minutes != null) start(minutes)
                        close()
                    },
                ) { Text(if (remaining > 0) "Restart timer" else "Start timer") }
                if (remaining > 0) {
                    TextButton(onClick = { cancel(); close() }) { Text("Cancel timer") }
                }
            }
        }
    }
}
