package com.taikoris.rhythmos

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

@Composable
internal fun CatalogShelfRow(shelf: CatalogShelf, model: MusicViewModel) {
    Text(shelf.title, style = MaterialTheme.typography.headlineSmall, modifier = Modifier.padding(top = 12.dp, bottom = 12.dp))
    val tracks = shelf.items.filterIsInstance<Track>()
    LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        items(shelf.items, key = CatalogItem::catalogKey) { item ->
            val video = (item as? Track)?.isVideo == true
            Column(
                Modifier.width(if (video) 186.dp else 136.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .clickable(role = Role.Button) {
                        when (item) {
                            is CatalogGroup -> model.openGroup(item)
                            is Track -> model.playCatalogTrack(tracks, item)
                        }
                    },
            ) {
                val image = when (item) {
                    is CatalogGroup -> item.artwork
                    is Track -> item.artwork
                }
                Artwork(image, Modifier.fillMaxWidth().height(if (video) 104.dp else 136.dp).clip(RoundedCornerShape(10.dp)))
                val title = when (item) {
                    is CatalogGroup -> item.title
                    is Track -> item.title
                }
                Text(
                    title, style = MaterialTheme.typography.titleMedium, maxLines = 2,
                    overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 6.dp),
                )
                val subtitle = when (item) {
                    is CatalogGroup -> item.kind
                    is Track -> item.artist
                }
                Text(subtitle, style = MaterialTheme.typography.bodySmall, color = Secondary,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
    Spacer(Modifier.height(14.dp))
}

internal fun MusicViewModel.playCatalogTrack(tracks: List<Track>, track: Track) {
    val index = tracks.indexOf(track)
    if (track.isVideo) watch(tracks, index) else play(tracks, index)
}

@Composable
internal fun CatalogGroupRow(group: CatalogGroup, open: () -> Unit) {
    ListItem(
        headlineContent = { Text(group.title, maxLines = 2, overflow = TextOverflow.Ellipsis) },
        supportingContent = {
            val description = group.subtitle.ifBlank { group.kind }
            Text(description, color = Secondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
        },
        leadingContent = { Artwork(group.artwork, Modifier.size(53.dp).clip(RoundedCornerShape(8.dp))) },
        modifier = Modifier.clip(RoundedCornerShape(10.dp)).clickable(role = Role.Button, onClick = open),
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
    )
}

@Composable
internal fun CatalogGroupScreen(
    group: CatalogGroup,
    model: MusicViewModel,
    actions: (Track) -> Unit,
    saveOffline: () -> Unit,
    modifier: Modifier,
) {
    val tracks = model.groupTracks
    val saved = model.playlists.any { it.sourceId == group.id }
    LazyColumn(modifier, contentPadding = PagePadding) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = model::closeGroup) {
                    Icon(Icons.AutoMirrored.Outlined.ArrowBack, "Back to results")
                }
                Text(group.kind, style = MaterialTheme.typography.titleMedium)
            }
            Row(
                Modifier.fillMaxWidth().padding(vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                Artwork(group.artwork, Modifier.size(84.dp).clip(RoundedCornerShape(12.dp)))
                Column(Modifier.weight(1f)) {
                    Text(group.title, style = MaterialTheme.typography.headlineSmall)
                    if (group.subtitle.isNotBlank()) {
                        Text(group.subtitle, color = Secondary, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
            if (tracks.isNotEmpty()) {
                androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = { model.playCatalogGroup() }) {
                        Icon(Icons.Filled.PlayArrow, null)
                        Spacer(Modifier.width(6.dp))
                        Text("Play all")
                    }
                    TextButton(enabled = !saved && !model.savingCatalog, onClick = { model.saveCatalogPlaylist() }) {
                        Text(if (saved) "Saved to Playlists" else "Save playlist")
                    }
                    TextButton(enabled = !model.savingCatalog, onClick = saveOffline) {
                        Text("Download playlist")
                    }
                }
                if (model.savingCatalog) CatalogLoading("Fetching the full playlist")
            }
        }
        itemsIndexed(tracks, key = { _, track -> track.id }) { index, track ->
            TrackRow(track, { model.playCatalogGroup(index, track.isVideo) }, { actions(track) }, watch = track.isVideo)
        }
        item {
            when {
                model.groupBusy -> CatalogLoading(if (tracks.isEmpty()) "Loading songs" else "Loading more songs")
                model.groupError -> TextButton(onClick = { model.loadGroup(more = tracks.isNotEmpty()) }) {
                    Text("Retry")
                }
                model.groupNext != null -> TextButton(onClick = { model.loadGroup(more = true) }) { Text("Load more songs") }
                tracks.isEmpty() -> Text("No playable tracks are listed here.", color = Secondary)
            }
        }
    }
}

@Composable
internal fun CatalogLoading(label: String) {
    Row(Modifier.padding(vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
        CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
        Spacer(Modifier.width(12.dp))
        Text(label, color = Secondary)
    }
}
