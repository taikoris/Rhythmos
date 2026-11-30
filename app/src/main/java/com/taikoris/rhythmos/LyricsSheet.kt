package com.taikoris.rhythmos

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun LyricsSheet(track: Track, model: MusicViewModel, close: () -> Unit) {
    val hasVideo = track.youtubeVideoId != null
    var captionsOnly by rememberSaveable(track.id) { mutableStateOf(false) }
    var attempt by remember(track.id, captionsOnly) { mutableIntStateOf(0) }
    val result by key(track, captionsOnly, attempt) {
        produceState<Result<Lyrics>?>(null) {
            value = runCatching { model.loadLyrics(track, captionsOnly) }.onFailure {
                if (it is CancellationException) throw it
            }
        }
    }
    ModalBottomSheet(
        onDismissRequest = close,
        containerColor = Surface,
        sheetGesturesEnabled = false,
        dragHandle = null,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
    ) {
        Column(Modifier.fillMaxWidth().fillMaxHeight(.87f)) {
            Column(Modifier.padding(start = 24.dp, end = 24.dp, top = 16.dp, bottom = 12.dp)) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text("Lyrics", Modifier.weight(1f), style = MaterialTheme.typography.headlineSmall)
                    IconButton(onClick = close) { Icon(Icons.Outlined.Close, "Close lyrics") }
                }
                Text(
                    "${track.title} · ${track.artist}", color = Secondary,
                    style = MaterialTheme.typography.bodyMedium, maxLines = 2, overflow = TextOverflow.Ellipsis,
                )
                if (hasVideo) {
                    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth().padding(top = 8.dp)) {
                        for ((index, label) in listOf("Lyrics", "Captions").withIndex()) {
                            val captionTab = index == 1
                            SegmentedButton(
                                selected = captionsOnly == captionTab, onClick = { captionsOnly = captionTab },
                                shape = SegmentedButtonDefaults.itemShape(index, 2),
                                colors = SegmentedButtonDefaults.colors(
                                    activeContainerColor = Raised, activeContentColor = Amber, activeBorderColor = Amber,
                                    inactiveContainerColor = Surface, inactiveContentColor = Secondary,
                                    inactiveBorderColor = Outline.copy(alpha = .56f),
                                ),
                            ) { Text(label) }
                        }
                    }
                }
            }
            HorizontalDivider(color = Outline.copy(alpha = .28f))
            val loaded = result
            when (val lyrics = loaded?.getOrNull()) {
                is Lyrics.Synced -> key(track.id, lyrics) {
                    TimedLyrics(lyrics.lines, track.id, "LRCLIB", model)
                }
                is Lyrics.Captions -> key(track.id, captionsOnly, lyrics) {
                    val transcript = lyrics.transcript
                    val source = buildList {
                        add("YouTube captions")
                        add(transcript.language)
                        if (transcript.automatic) add("Auto-generated")
                    }.joinToString(" · ")
                    TimedLyrics(transcript.lines, track.id, source, model)
                }
                is Lyrics.Plain -> LazyColumn(
                    Modifier.fillMaxSize(), contentPadding = PaddingValues(horizontal = 24.dp, vertical = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    overscrollEffect = null,
                ) {
                    item { Text("Plain lyrics", color = Secondary, style = MaterialTheme.typography.labelLarge) }
                    item { Text(lyrics.text, style = MaterialTheme.typography.bodyLarge) }
                }
                Lyrics.Instrumental -> LyricStatus("Instrumental track")
                Lyrics.Unavailable -> LyricStatus(
                    if (captionsOnly) "No YouTube captions found for this video." else "No lyrics found for this track.",
                )
                null -> if (loaded == null) {
                    LyricStatus(if (captionsOnly) "Finding captions…" else "Finding lyrics…")
                } else {
                    val item = if (captionsOnly) "captions" else "lyrics"
                    LyricStatus("Couldn't load $item. Try again.") { attempt++ }
                }
            }
        }
    }
}

@Composable
private fun TimedLyrics(lines: List<LyricLine>, trackId: String, source: String, model: MusicViewModel) {
    val playback = model.playback
    val isCurrent = playback.track?.id == trackId
    var position by remember { mutableLongStateOf(if (isCurrent) model.position() else 0L) }
    LaunchedEffect(isCurrent, playback.playing, playback.buffering, model.positionRevision) {
        if (!isCurrent) return@LaunchedEffect
        do {
            position = model.position()
            if (!playback.playing) break
            delay(120)
        } while (true)
    }
    val cueIndex by remember(lines) {
        derivedStateOf {
            val found = lines.binarySearchBy(position, selector = LyricLine::position)
            if (found >= 0) found else -found - 2
        }
    }
    val activeIndex by remember(lines) {
        derivedStateOf {
            val line = lines.getOrNull(cueIndex)
            if (line != null && (line.endPosition == null || position < line.endPosition)) cueIndex else -1
        }
    }
    val list = rememberLazyListState()
    var following by rememberSaveable { mutableStateOf(true) }
    val manualScroll = remember {
        object : NestedScrollConnection {
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                if (source == NestedScrollSource.UserInput && available.y != 0f) following = false
                return Offset.Zero
            }
        }
    }
    LaunchedEffect(cueIndex, following, isCurrent) {
        if (!following || !isCurrent || lines.isEmpty()) return@LaunchedEffect
        val target = cueIndex.coerceAtLeast(0)
        val layout = list.layoutInfo
        val visible = layout.visibleItemsInfo.any {
            it.index == target && it.offset >= layout.viewportStartOffset &&
                it.offset + it.size <= layout.viewportEndOffset
        }
        if (!visible) list.scrollToItem(target, -layout.viewportSize.height / 4)
    }
    Column(Modifier.fillMaxSize()) {
        Row(
            Modifier.fillMaxWidth().heightIn(min = 48.dp).padding(horizontal = 24.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(source, color = Ink, style = MaterialTheme.typography.labelLarge)
                Text("Tap a line to seek", color = Secondary, style = MaterialTheme.typography.bodyMedium,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            if (!following) TextButton(onClick = { following = true }) { Text("Follow playback") }
        }
        LazyColumn(
            state = list, modifier = Modifier.fillMaxWidth().weight(1f).nestedScroll(manualScroll),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
            overscrollEffect = null,
        ) {
            itemsIndexed(lines) { index, line ->
                if (line.text.isBlank()) {
                    Spacer(Modifier.height(16.dp))
                } else {
                    val active = isCurrent && index == activeIndex
                    val shape = RoundedCornerShape(12.dp)
                    val timestamp = timeLabel(line.position)
                    Row(
                        Modifier.fillMaxWidth().heightIn(min = 48.dp).clip(shape)
                            .then(if (active) Modifier.background(Raised) else Modifier)
                            .clickable(enabled = isCurrent, onClickLabel = "Seek to $timestamp", role = Role.Button) {
                                model.seekTo(line.position)
                                following = true
                            }
                            .semantics { selected = active }
                            .padding(horizontal = 12.dp, vertical = 12.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(timestamp, Modifier.widthIn(min = 40.dp).padding(top = 2.dp),
                            color = if (active) Amber else Secondary, style = MaterialTheme.typography.labelMedium)
                        Text(line.text, Modifier.weight(1f), color = if (active) Amber else Ink,
                            style = MaterialTheme.typography.titleMedium)
                    }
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
