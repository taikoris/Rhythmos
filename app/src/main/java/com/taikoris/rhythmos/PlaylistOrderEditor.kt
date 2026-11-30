package com.taikoris.rhythmos

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ArrowDownward
import androidx.compose.material.icons.outlined.ArrowUpward
import androidx.compose.material.icons.outlined.DragHandle
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import kotlinx.coroutines.delay
import kotlin.math.abs

@Composable
internal fun PlaylistOrderEditor(playlist: Playlist, save: (List<String>) -> Unit, close: () -> Unit, modifier: Modifier) {
    val byId = remember(playlist.tracks) { playlist.tracks.associateBy(Track::id) }
    var order by rememberSaveable(playlist.id) { mutableStateOf(ArrayList(playlist.tracks.map(Track::id))) }
    val tracks = order.mapNotNull(byId::get)
    val list = rememberLazyListState()
    var dragged by remember { mutableStateOf<String?>(null) }
    var center by remember { mutableFloatStateOf(0f) }
    val edge = with(LocalDensity.current) { 60.dp.toPx() }

    fun move(id: String, target: Int) {
        val from = order.indexOf(id)
        if (from >= 0 && target in order.indices && from != target) {
            order = ArrayList(order).apply { add(target, removeAt(from)) }
        }
    }

    fun updateTarget(id: String) {
        val layout = list.layoutInfo
        val candidate = layout.visibleItemsInfo.filter { it.index > 0 }.minByOrNull {
            abs(it.offset - layout.viewportStartOffset + it.size / 2f - center)
        } ?: return
        move(id, candidate.index - 1)
    }

    LaunchedEffect(dragged) {
        val id = dragged ?: return@LaunchedEffect
        while (dragged == id) {
            val height = list.layoutInfo.viewportSize.height
            val step = when {
                center < edge -> (center - edge) * .22f
                center > height - edge -> (center - height + edge) * .22f
                else -> 0f
            }.coerceIn(-28f, 28f)
            if (step != 0f && list.scrollBy(step) != 0f) updateTarget(id)
            delay(16)
        }
    }

    BackHandler(onBack = close)
    LazyColumn(modifier, state = list, contentPadding = PagePadding) {
        item(key = "reorder-header") {
            Row(
                Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                TextButton(onClick = close) { Text("Cancel") }
                TextButton(onClick = { save(order) }) { Text("Save order") }
            }
            Text("Reorder songs", style = MaterialTheme.typography.headlineSmall)
            Text("Drag a handle or use the arrows.", Modifier.padding(bottom = 12.dp), color = Secondary)
        }
        itemsIndexed(tracks, key = { _, track -> track.id }) { index, track ->
            val active = dragged == track.id
            Row(
                Modifier.fillMaxWidth().heightIn(min = 64.dp)
                    .then(if (active) Modifier.zIndex(1f).graphicsLayer {
                        val layout = list.layoutInfo
                        val item = layout.visibleItemsInfo.firstOrNull { it.key == track.id }
                        if (item != null) translationY = center - (item.offset - layout.viewportStartOffset + item.size / 2f)
                    } else Modifier.animateItem())
                    .clip(RoundedCornerShape(10.dp)).background(if (active) Raised else Background),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.Outlined.DragHandle, "Drag to move ${track.title}",
                    Modifier.size(48.dp).pointerInput(track.id, list) {
                        detectVerticalDragGestures(
                            onDragStart = {
                                val layout = list.layoutInfo
                                val start = layout.visibleItemsInfo.firstOrNull { it.key == track.id }
                                if (start != null) {
                                    center = start.offset - layout.viewportStartOffset + start.size / 2f
                                    dragged = track.id
                                }
                            },
                            onDragEnd = { dragged = null },
                            onDragCancel = { dragged = null },
                        ) { change, delta ->
                            if (dragged == track.id) {
                                change.consume()
                                center += delta
                                updateTarget(track.id)
                            }
                        }
                    }.padding(12.dp), tint = Amber)
                Text(track.title, Modifier.weight(1f), maxLines = 2, overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.bodyLarge)
                IconButton(onClick = { move(track.id, index - 1) }, enabled = index > 0) {
                    Icon(Icons.Outlined.ArrowUpward, "Move up ${track.title}")
                }
                IconButton(onClick = { move(track.id, index + 1) }, enabled = index < tracks.lastIndex) {
                    Icon(Icons.Outlined.ArrowDownward, "Move down ${track.title}")
                }
            }
        }
    }
}
