package com.taikoris.rhythmos

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun LyricsSheet(track: Track, model: MusicViewModel, close: () -> Unit) {
    var attempt by remember { mutableIntStateOf(0) }
    val result by produceState<Result<Lyrics>?>(null, track, attempt) {
        value = null
        value = runCatching { model.loadLyrics(track) }.onFailure {
            if (it is CancellationException) throw it
        }
    }
    ModalBottomSheet(
        onDismissRequest = close,
        containerColor = Surface,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
    ) {
        Column(Modifier.fillMaxWidth().fillMaxHeight(.87f)) {
            Column(Modifier.padding(start = 24.dp, end = 24.dp, bottom = 12.dp)) {
                Text("Lyrics", style = MaterialTheme.typography.headlineSmall)
                Text(
                    "${track.title} · ${track.artist}", color = Secondary,
                    style = MaterialTheme.typography.bodyMedium, maxLines = 2, overflow = TextOverflow.Ellipsis,
                )
            }
            HorizontalDivider(color = Outline.copy(alpha = .28f))
            val loaded = result
            when (val lyrics = loaded?.getOrNull()) {
                is Lyrics.Synced -> key(track.id) { TimedLyrics(lyrics.lines, track.id, model) }
                is Lyrics.Plain -> LazyColumn(
                    Modifier.fillMaxSize(), contentPadding = PaddingValues(horizontal = 24.dp, vertical = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    item { Text("Plain lyrics", color = Secondary, style = MaterialTheme.typography.labelLarge) }
                    item { Text(lyrics.text, style = MaterialTheme.typography.bodyLarge) }
                }
                Lyrics.Instrumental -> LyricStatus("Instrumental track")
                Lyrics.Unavailable -> LyricStatus("Lyrics aren't available for this track.")
                null -> if (loaded == null) LyricStatus("Finding lyrics…") else {
                    LyricStatus("Couldn't load lyrics. Check your connection.") { attempt++ }
                }
            }
        }
    }
}

@Composable
private fun TimedLyrics(lines: List<LyricLine>, trackId: String, model: MusicViewModel) {
    val playback = model.playback
    var position by remember { mutableLongStateOf(model.position()) }
    LaunchedEffect(playback.playing, playback.buffering, model.positionRevision) {
        do {
            position = model.position()
            if (!playback.playing) break
            delay(120)
        } while (true)
    }
    val found = lines.binarySearchBy(position, selector = LyricLine::position)
    val activeIndex = if (found >= 0) found else -found - 2
    val list = rememberLazyListState()
    var following by remember { mutableStateOf(true) }
    val dragging by list.interactionSource.collectIsDraggedAsState()
    LaunchedEffect(dragging) { if (dragging) following = false }
    LaunchedEffect(lines, activeIndex, following) {
        if (following && !dragging) {
            list.scrollToItem(activeIndex.coerceAtLeast(0), -list.layoutInfo.viewportSize.height / 4)
        }
    }
    Column(Modifier.fillMaxSize()) {
        Row(
            Modifier.fillMaxWidth().heightIn(min = 48.dp).padding(horizontal = 24.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("Tap a line to seek", Modifier.weight(1f), color = Secondary, style = MaterialTheme.typography.bodyMedium)
            if (!following) TextButton(onClick = { following = true }) { Text("Follow lyrics") }
        }
        LazyColumn(
            state = list, modifier = Modifier.fillMaxWidth().weight(1f),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            itemsIndexed(lines, key = { _, line -> line.position }) { index, line ->
                if (line.text.isBlank()) {
                    Spacer(Modifier.height(16.dp))
                } else {
                    val active = index == activeIndex
                    val shape = RoundedCornerShape(12.dp)
                    Text(
                        line.text,
                        Modifier.fillMaxWidth().heightIn(min = 48.dp).clip(shape)
                            .then(if (active) Modifier.background(Raised) else Modifier)
                            .clickable(onClickLabel = "Seek to ${timeLabel(line.position)}", role = Role.Button) {
                                if (model.playback.track?.id == trackId) {
                                    model.seekTo(line.position)
                                    following = true
                                }
                            }
                            .semantics { selected = active }
                            .padding(horizontal = 12.dp, vertical = 12.dp),
                        color = if (active) Amber else Ink,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = if (active) FontWeight.Bold else FontWeight.Normal,
                    )
                }
            }
        }
    }
}

@Composable
private fun LyricStatus(text: String, retry: (() -> Unit)? = null) {
    Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(text, color = Secondary, style = MaterialTheme.typography.bodyLarge)
            if (retry != null) TextButton(onClick = retry) { Text("Retry") }
        }
    }
}
