@file:androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)

package com.taikoris.rhythmos

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.QueueMusic
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.outlined.AudioFile
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.DownloadDone
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material.icons.outlined.FileOpen
import androidx.compose.material.icons.outlined.MoreHoriz
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.media3.exoplayer.offline.Download
import coil.compose.AsyncImage

internal val PagePadding = PaddingValues(start = 20.dp, end = 20.dp, top = 10.dp, bottom = 20.dp)
private val Moods = listOf("Lo-fi", "Indie", "Bangla", "Focus")

@Composable
internal fun DiscoverScreen(
    model: MusicViewModel,
    actions: (Track) -> Unit,
    browse: (String) -> Unit,
    search: () -> Unit,
    modifier: Modifier,
) {
    val recent = model.recent
    val shelves = model.discoverShelves
    LaunchedEffect(Unit) {
        if (shelves.isEmpty()) model.loadDiscover()
    }
    LazyColumn(modifier, contentPadding = PagePadding) {
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    androidx.compose.foundation.Image(
                        painterResource(R.drawable.ic_rhythmos), null,
                        modifier = Modifier.size(35.dp).clip(CircleShape),
                    )
                    Spacer(Modifier.width(8.dp))
                    Text("Rhythmos", style = MaterialTheme.typography.titleLarge)
                }
                IconButton(onClick = search) { Icon(Icons.Outlined.Search, "Search music") }
            }
            Spacer(Modifier.height(14.dp))
            Text("Discover", style = MaterialTheme.typography.displaySmall)
            Spacer(Modifier.height(12.dp))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                for (mood in Moods) MoodChip(mood) { browse(moodSearch(mood)) }
            }
        }
        itemsIndexed(shelves, key = { index, shelf -> "$index-${shelf.title}" }) { _, shelf ->
            CatalogShelfRow(shelf, model)
        }
        item {
            when {
                model.discoverBusy -> CatalogLoading("Loading YouTube Music")
                model.discoverError -> TextButton(onClick = model::loadDiscover) {
                    Text("Retry Discover")
                }
            }
        }
        if (recent.isNotEmpty()) {
            item { Text("Recently played", style = MaterialTheme.typography.headlineSmall,
                modifier = Modifier.padding(top = 18.dp, bottom = 8.dp)) }
            itemsIndexed(recent, key = { _, track -> track.id }) { index, track ->
                TrackRow(track, { model.play(recent, index) }, { actions(track) })
            }
        } else if (shelves.isEmpty() && !model.discoverBusy) {
            item { FeaturedMix { model.play(nightDrive) } }
            itemsIndexed(nightDrive, key = { _, track -> track.id }) { index, track ->
                TrackRow(track, { model.play(nightDrive, index) }, { actions(track) })
            }
        }
    }
}

private fun moodSearch(label: String) = when (label) {
    "Lo-fi" -> "lofi chill beats"
    "Indie" -> "indie acoustic"
    "Bangla" -> "Bangla popular songs"
    else -> "instrumental music"
}

@Composable
private fun FeaturedMix(play: () -> Unit) {
    Box(
        modifier = Modifier.fillMaxWidth().heightIn(min = 200.dp)
            .clip(RoundedCornerShape(20.dp)).background(Raised),
        contentAlignment = Alignment.BottomStart,
    ) {
        Artwork(nightDrive.first(), Modifier.matchParentSize(), ContentScale.Crop)
        Box(
            Modifier.matchParentSize().background(
                Brush.verticalGradient(listOf(Color(0x2048200E), Color(0xE621130B)))
            ),
        )
        Row(
            Modifier.fillMaxWidth().padding(18.dp),
            verticalAlignment = Alignment.Bottom,
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Column(Modifier.weight(1f)) {
                Text("Night Drive", style = MaterialTheme.typography.headlineSmall, color = Ink)
                Text(
                    "Tycho, Nujabes, WYS and more", style = MaterialTheme.typography.bodyMedium, color = Ink,
                )
            }
            FilledIconButton(
                onClick = play, modifier = Modifier.size(52.dp),
                colors = IconButtonDefaults.filledIconButtonColors(containerColor = Amber, contentColor = OnAmber),
            ) { Icon(Icons.Filled.PlayArrow, "Play Night Drive") }
        }
    }
}

@Composable
internal fun SearchScreen(
    model: MusicViewModel,
    actions: (Track) -> Unit,
    modifier: Modifier,
) {
    val focus = LocalFocusManager.current
    val results = model.results
    val tracks = results.filterIsInstance<Track>()
    val error = model.searchError
    val list = rememberLazyListState()
    LaunchedEffect(model.query, model.searchFilter) { list.scrollToItem(0) }
    LaunchedEffect(model.searchCursor, model.moreError) {
        if (model.searchCursor != null && !model.moreError) {
            snapshotFlow { list.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: -1 }.collect { last ->
                if (results.size >= 12 && last >= results.size - 2) model.loadMoreSearch()
            }
        }
    }
    LazyColumn(modifier, state = list, contentPadding = PagePadding) {
        item {
            PageTitle("Search")
            OutlinedTextField(
                value = model.query, onValueChange = { model.search(it) },
                modifier = Modifier.fillMaxWidth(), label = { Text("Songs, videos or YouTube link") },
                leadingIcon = { Icon(Icons.Outlined.Search, null) },
                trailingIcon = {
                    if (model.query.isNotEmpty()) {
                        IconButton(onClick = { model.search("") }) { Icon(Icons.Outlined.Close, "Clear search") }
                    }
                },
                singleLine = true, shape = RoundedCornerShape(18.dp),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = {
                    model.search(model.query, immediate = true)
                    focus.clearFocus()
                }),
            )
            Row(
                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(top = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                for (filter in SearchFilter.entries) {
                    MoodChip(filter.label, model.searchFilter == filter) {
                        focus.clearFocus()
                        model.filterSearch(filter)
                    }
                }
            }
            Spacer(Modifier.height(12.dp))
        }
        when {
            model.query.isBlank() -> item {
                Text("Browse by mood", style = MaterialTheme.typography.headlineSmall)
                Spacer(Modifier.height(8.dp))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    for (mood in Moods) MoodChip(mood) {
                        focus.clearFocus()
                        model.search(moodSearch(mood), immediate = true, filter = SearchFilter.Songs)
                    }
                }
            }
            model.searchBusy -> item { CatalogLoading("Searching YouTube") }
            error != null -> item {
                EmptyState(Icons.Outlined.Search, "Search unavailable", error, "Try again") {
                    model.search(model.query, immediate = true)
                }
            }
            results.isEmpty() -> item {
                EmptyState(Icons.Outlined.Search, "No results", "Try a different filter, title or YouTube link.")
            }
            else -> {
                items(results, key = CatalogItem::catalogKey) { result ->
                    when (result) {
                        is CatalogGroup -> CatalogGroupRow(result) {
                            focus.clearFocus()
                            model.openGroup(result)
                        }
                        is Track -> TrackRow(result, {
                            focus.clearFocus()
                            model.playCatalogTrack(tracks, result)
                        }, { actions(result) }, watch = result.isVideo)
                    }
                }
                item {
                    if (model.loadingMore) {
                        CatalogLoading("Loading more results")
                    } else if (model.searchCursor != null) {
                        TextButton(onClick = model::loadMoreSearch) {
                            Text(if (model.moreError) "Retry loading results" else "Load more results")
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun LibraryScreen(
    model: MusicViewModel,
    collection: Collection,
    select: (Collection) -> Unit,
    playlistId: String?,
    openPlaylist: (String?) -> Unit,
    play: (List<Track>, Int) -> Unit,
    actions: (Track) -> Unit,
    import: () -> Unit,
    search: () -> Unit,
    modifier: Modifier,
) {
    val playlist = if (collection == Collection.Playlists) {
        model.playlists.firstOrNull { it.id == playlistId }
    } else null
    if (playlist != null) {
        PlaylistDetail(playlist, model, { openPlaylist(null) }, actions, search, modifier)
        return
    }
    var creatingPlaylist by rememberSaveable { mutableStateOf(false) }
    val tracks = when (collection) {
        Collection.Liked -> model.favorites
        Collection.Downloads -> model.offline.filter { it.state == Download.STATE_COMPLETED }.map { it.track }
        Collection.Device -> model.imported
        Collection.Playlists -> emptyList()
    }
    LazyColumn(modifier, contentPadding = PagePadding) {
        item {
            PageTitle("Library")
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                for (tab in Collection.entries) {
                    MoodChip(tab.label, selected = collection == tab) { select(tab) }
                }
            }
            Spacer(Modifier.height(9.dp))
            if (collection == Collection.Playlists && model.playlists.isNotEmpty()) {
                TextButton(onClick = { creatingPlaylist = true }) {
                    Icon(Icons.Outlined.Add, null, Modifier.size(20.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("New playlist")
                }
            } else if (tracks.isNotEmpty()) {
                Row(
                    Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    TextButton(onClick = { play(tracks, 0) }) {
                        Icon(Icons.Filled.PlayArrow, null, Modifier.size(21.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Play all")
                    }
                    if (collection == Collection.Device) TextButton(onClick = import) { Text("Import files") }
                }
            }
        }
        if (collection == Collection.Playlists && model.playlists.isNotEmpty()) {
            items(model.playlists, key = Playlist::id) { saved ->
                PlaylistRow(saved) { openPlaylist(saved.id) }
            }
        } else if (collection == Collection.Downloads && model.offline.isNotEmpty()) {
            itemsIndexed(model.offline, key = { _, item -> item.track.id }) { _, item ->
                val index = tracks.indexOfFirst { it.id == item.track.id }
                val ready = index >= 0
                TrackRow(
                    item.track,
                    onPlay = { if (ready) play(tracks, index) else actions(item.track) },
                    onActions = { actions(item.track) },
                    detail = downloadLabel(item),
                    isDownloaded = ready,
                )
            }
        } else if (tracks.isNotEmpty()) {
            itemsIndexed(tracks, key = { _, track -> track.id }) { index, track ->
                TrackRow(track, { play(tracks, index) }, { actions(track) })
            }
        } else {
            item {
                when (collection) {
                    Collection.Liked -> EmptyState(
                        Icons.Outlined.FavoriteBorder, "Your favorite songs",
                        "Like a song from its options to keep it here.", "Find songs", search,
                    )
                    Collection.Downloads -> EmptyState(
                        Icons.Outlined.DownloadDone, "Listen offline",
                        "Use Download in a song’s options to save it here.", "Find songs", search,
                    )
                    Collection.Device -> EmptyState(
                        Icons.Outlined.AudioFile, "Play your own music",
                        "Add audio files from your phone.", "Import files", import,
                    )
                    Collection.Playlists -> EmptyState(
                        Icons.AutoMirrored.Outlined.QueueMusic, "Your playlists",
                        "Group songs you like to play together.", "New playlist",
                    ) { creatingPlaylist = true }
                }
            }
        }
    }
    if (creatingPlaylist) {
        PlaylistNameDialog("New playlist", "", { creatingPlaylist = false }) {
            model.createPlaylist(it)
            creatingPlaylist = false
        }
    }
}

@Composable
internal fun TrackRow(
    track: Track,
    onPlay: () -> Unit,
    onActions: () -> Unit,
    detail: String? = null,
    isDownloaded: Boolean = false,
    watch: Boolean = false,
) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 70.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(
            Modifier.weight(1f).clip(RoundedCornerShape(10.dp))
                .clickable(onClickLabel = when {
                    watch -> "Watch"
                    detail == null || isDownloaded -> "Play"
                    else -> "Download options"
                },
                    role = Role.Button, onClick = onPlay)
                .padding(vertical = 7.dp, horizontal = 2.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Artwork(track, Modifier.size(if (watch) 94.dp else 53.dp, 53.dp).clip(RoundedCornerShape(8.dp)))
            Column(Modifier.weight(1f)) {
                Text(
                    track.title, style = MaterialTheme.typography.titleMedium,
                    maxLines = 2, overflow = TextOverflow.Ellipsis,
                )
                Text(
                    detail ?: listOfNotNull(track.artist, track.durationLabel).joinToString(" · "),
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (isDownloaded) Amber else Secondary,
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
            }
        }
        IconButton(onClick = onActions) { Icon(Icons.Outlined.MoreHoriz, "Options for ${track.title}", tint = Secondary) }
    }
}

@Composable
internal fun Artwork(track: Track, modifier: Modifier = Modifier, scale: ContentScale = ContentScale.Crop) =
    Artwork(track.artwork, modifier, scale)

@Composable
internal fun Artwork(url: String?, modifier: Modifier = Modifier, scale: ContentScale = ContentScale.Crop) {
    Box(modifier.background(Raised), contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val radius = size.minDimension * .34f
            for (ring in 1..5) {
                drawCircle(Amber.copy(alpha = .13f), radius * ring / 5f, style = Stroke(width = 1.dp.toPx()))
            }
            drawCircle(Amber.copy(alpha = .4f), radius * .16f)
        }
        if (url != null) {
            AsyncImage(url, contentDescription = null, Modifier.fillMaxSize(), contentScale = scale)
        }
    }
}

@Composable
private fun MoodChip(label: String, selected: Boolean = false, onClick: () -> Unit) {
    FilterChip(
        selected = selected, onClick = onClick, label = { Text(label) },
        modifier = Modifier.heightIn(min = 48.dp), shape = CircleShape,
        colors = FilterChipDefaults.filterChipColors(
            containerColor = Surface, labelColor = Ink, selectedContainerColor = Amber, selectedLabelColor = OnAmber,
        ),
        border = null,
    )
}

@Composable
private fun PageTitle(title: String) {
    Spacer(Modifier.height(12.dp))
    Text(title, style = MaterialTheme.typography.displaySmall)
    Spacer(Modifier.height(17.dp))
}

@Composable
private fun EmptyState(
    icon: ImageVector,
    title: String,
    caption: String,
    action: String? = null,
    onAction: () -> Unit = {},
) {
    Column(
        Modifier.fillMaxWidth().padding(vertical = 24.dp),
        verticalArrangement = Arrangement.spacedBy(9.dp),
    ) {
        Icon(icon, null, tint = Amber, modifier = Modifier.size(32.dp))
        Text(title, style = MaterialTheme.typography.headlineSmall)
        Text(caption, color = Secondary, style = MaterialTheme.typography.bodyLarge)
        if (action != null) {
            Button(onClick = onAction, colors = ButtonDefaults.buttonColors()) {
                if (action == "Import files") {
                    Icon(Icons.Outlined.FileOpen, null, Modifier.size(19.dp))
                    Spacer(Modifier.width(7.dp))
                }
                Text(action, fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

internal fun downloadLabel(item: OfflineTrack): String = when (item.state) {
    Download.STATE_COMPLETED -> "Available offline"
    Download.STATE_DOWNLOADING -> if (item.percent < 0) "Downloading" else "Downloading · ${item.percent}%"
    Download.STATE_FAILED -> "Download failed"
    Download.STATE_REMOVING -> "Removing"
    Download.STATE_STOPPED -> "Paused"
    else -> "Waiting for connection"
}
