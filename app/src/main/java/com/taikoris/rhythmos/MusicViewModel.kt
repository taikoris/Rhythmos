@file:androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)

package com.taikoris.rhythmos

import android.app.Application
import android.content.ComponentName
import android.content.Intent
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.media3.common.C
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.exoplayer.offline.Download
import androidx.media3.exoplayer.offline.DownloadManager
import androidx.media3.exoplayer.offline.DownloadRequest
import androidx.media3.exoplayer.offline.DownloadService
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import java.io.IOException
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject

internal data class Playback(
    val track: Track? = null,
    val playing: Boolean = false,
    val buffering: Boolean = false,
    val canGoBack: Boolean = false,
    val canGoForward: Boolean = false,
    val queue: List<Track> = emptyList(),
    val queueIndex: Int = 0,
    val repeat: Int = Player.REPEAT_MODE_OFF,
    val watching: Boolean = false,
    val error: String? = null,
)

internal data class OfflineTrack(val track: Track, val state: Int, val percent: Int)

internal class MusicViewModel(application: Application) : AndroidViewModel(application) {
    private val app = application as RhythmosApp
    private val library = MusicLibrary(application)
    private val downloads = app.downloads
    private val controllerFuture = MediaController.Builder(
        app, SessionToken(app, ComponentName(app, PlaybackService::class.java)),
    ).buildAsync()
    private var controller: MediaController? = null
    private var pendingPlayback: PendingPlayback? = null
    private data class PendingPlayback(val tracks: List<Track>, val index: Int, val watch: Boolean)

    var playback by mutableStateOf(Playback())
        private set
    var playerOpen by mutableStateOf(false)
    var downloadsRequested by mutableStateOf(false)
        private set
    var query by mutableStateOf("")
        private set
    var searchFilter by mutableStateOf(SearchFilter.All)
        private set
    var results by mutableStateOf<List<CatalogItem>>(emptyList())
        private set
    var searchBusy by mutableStateOf(false)
        private set
    var searchError by mutableStateOf<String?>(null)
        private set
    var searchCursor by mutableStateOf<SearchCursor?>(null)
        private set
    var loadingMore by mutableStateOf(false)
        private set
    var moreError by mutableStateOf(false)
        private set
    var discoverShelves by mutableStateOf<List<CatalogShelf>>(emptyList())
        private set
    var discoverBusy by mutableStateOf(false)
        private set
    var discoverError by mutableStateOf(false)
        private set
    var catalogGroup by mutableStateOf<CatalogGroup?>(null)
        private set
    var groupTracks by mutableStateOf<List<Track>>(emptyList())
        private set
    var groupBusy by mutableStateOf(false)
        private set
    var groupError by mutableStateOf(false)
        private set
    var groupNext by mutableStateOf<String?>(null)
        private set
    val videoPlayer: Player? get() = controller
    var offline by mutableStateOf<List<OfflineTrack>>(emptyList())
        private set
    var favorites by mutableStateOf(library.read("favorites"))
        private set
    var recent by mutableStateOf(library.read("recent"))
        private set
    var imported by mutableStateOf(library.read("files"))
        private set
    var playlists by mutableStateOf(library.readPlaylists())
        private set
    val sleepDeadline get() = app.sleepTimer.deadline
    var message by mutableStateOf<String?>(null)
        private set
    private var queryJob: Job? = null
    private var groupJob: Job? = null
    private var offlineJob: Job? = null
    private var refreshAgain = false

    private val playerListener = object : Player.Listener {
        override fun onEvents(player: Player, events: Player.Events) = showPlayer(player)
    }
    private val downloadListener = object : DownloadManager.Listener {
        override fun onInitialized(downloadManager: DownloadManager) = readDownloads()
        override fun onDownloadChanged(manager: DownloadManager, download: Download, finalException: Exception?) {
            readDownloads()
        }
        override fun onDownloadRemoved(manager: DownloadManager, download: Download) = readDownloads()
    }

    init {
        controllerFuture.addListener({
            runCatching { controllerFuture.get() }.onSuccess { player ->
                controller = player
                player.addListener(playerListener)
                showPlayer(player)
                pendingPlayback?.let { playQueue(it.tracks, it.index, it.watch) }
                pendingPlayback = null
            }.onFailure {
                pendingPlayback = null
                message = "Music controls could not start."
            }
        }, ContextCompat.getMainExecutor(app))
        downloads.addListener(downloadListener)
        if (downloads.isInitialized) readDownloads()
    }

    fun handleIntent(intent: Intent) {
        if (intent.getBooleanExtra(PlaybackService.OPEN_PLAYER, false)) playerOpen = true
        if (intent.getBooleanExtra(OfflineService.OPEN_DOWNLOADS, false)) downloadsRequested = true
    }

    fun handledDownloadsRequest() { downloadsRequested = false }

    fun search(value: String, immediate: Boolean = false, filter: SearchFilter = searchFilter) {
        query = value
        searchFilter = filter
        val term = value.trim()
        queryJob?.cancel()
        results = emptyList()
        searchError = null
        searchCursor = null
        loadingMore = false
        moreError = false
        searchBusy = term.isNotEmpty()
        if (term.isEmpty()) return
        queryJob = viewModelScope.launch {
            if (!immediate) delay(360)
            try {
                val page = withContext(Dispatchers.IO) { app.catalog.search(term, filter) }
                results = page.items
                searchCursor = page.next
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                searchError = if (error is IOException) {
                    "YouTube couldn’t return results. Check the link or your connection and try again."
                } else {
                    "This search could not be completed. Try again."
                }
            }
            searchBusy = false
        }
    }

    fun filterSearch(filter: SearchFilter) {
        if (searchFilter == filter) return
        search(query, immediate = true, filter = filter)
    }

    fun loadMoreSearch() {
        val cursor = searchCursor ?: return
        if (searchBusy || loadingMore) return
        val term = query.trim()
        val filter = searchFilter
        loadingMore = true
        moreError = false
        queryJob = viewModelScope.launch {
            try {
                val page = withContext(Dispatchers.IO) { app.catalog.search(term, filter, cursor) }
                results = (results + page.items).distinctBy(CatalogItem::catalogKey)
                searchCursor = page.next?.takeIf { it != cursor }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                moreError = true
            }
            loadingMore = false
        }
    }

    fun loadDiscover() {
        if (discoverBusy) return
        discoverBusy = true
        discoverError = false
        viewModelScope.launch {
            try {
                discoverShelves = app.catalog.discover()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                discoverError = true
            }
            discoverBusy = false
        }
    }

    fun openGroup(group: CatalogGroup) {
        groupJob?.cancel()
        catalogGroup = group
        groupTracks = emptyList()
        groupNext = null
        groupBusy = false
        loadGroup()
    }

    fun closeGroup() {
        groupJob?.cancel()
        catalogGroup = null
    }

    fun loadGroup(more: Boolean = false) {
        val group = catalogGroup ?: return
        if (groupBusy) return
        val cursor = if (more) groupNext ?: return else null
        groupBusy = true
        groupError = false
        groupJob = viewModelScope.launch {
            try {
                val page = withContext(Dispatchers.IO) { app.catalog.collection(group, cursor) }
                groupTracks = (groupTracks + page.items).distinctBy(Track::id)
                groupNext = page.next?.takeIf { it != cursor }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                groupError = true
            }
            groupBusy = false
        }
    }

    fun play(tracks: List<Track>, index: Int = 0) = playQueue(tracks, index, false)

    fun watch(tracks: List<Track>, index: Int) {
        playerOpen = true
        playQueue(tracks, index, true)
    }

    private fun playQueue(tracks: List<Track>, index: Int, watch: Boolean) {
        if (index !in tracks.indices) return
        val player = controller ?: run {
            pendingPlayback = PendingPlayback(tracks, index, watch)
            return
        }
        val items = tracks.mapIndexed { position, track ->
            track.mediaItem(watch && (position == index || track.isVideo))
        }
        player.setMediaItems(items, index, C.TIME_UNSET)
        player.prepare()
        player.play()
    }

    fun switchVideo() {
        val player = controller ?: return
        val track = Track.fromItem(player.currentMediaItem)?.takeIf { it.localUri == null } ?: return
        val index = player.currentMediaItemIndex
        val position = player.currentPosition.coerceAtLeast(0)
        val playing = player.playWhenReady || player.playerError != null
        val watch = !Track.isWatching(player.currentMediaItem)
        player.replaceMediaItem(index, track.mediaItem(watch))
        player.seekTo(index, position)
        player.prepare()
        player.playWhenReady = playing
    }

    fun playNext(track: Track) {
        val player = controller ?: return
        if (player.mediaItemCount == 0) {
            play(listOf(track))
            return
        }
        player.addMediaItem(player.currentMediaItemIndex + 1, track.mediaItem())
        message = "Added to play next"
    }

    fun shuffleUpcoming() {
        val player = controller ?: return
        val firstUpcoming = player.currentMediaItemIndex + 1
        val order = (firstUpcoming until player.mediaItemCount).toMutableList()
        if (order.size < 2) return
        val shuffled = order.shuffled().let { if (it == order) it.drop(1) + it.first() else it }
        for ((destination, original) in shuffled.withIndex()) {
            val source = order.indexOf(original)
            if (source != destination) {
                player.moveMediaItem(firstUpcoming + source, firstUpcoming + destination)
                order.add(destination, order.removeAt(source))
            }
        }
        message = "Shuffled upcoming songs"
    }

    fun removeFromQueue(index: Int, trackId: String) {
        val player = controller ?: return
        if (index > player.currentMediaItemIndex && index < player.mediaItemCount &&
            player.getMediaItemAt(index).mediaId == trackId
        ) {
            player.removeMediaItem(index)
        }
    }

    fun startSleepTimer(minutes: Int) = app.sleepTimer.start(minutes)
    fun cancelSleepTimer() = app.sleepTimer.cancel()

    fun toggle() {
        val player = controller ?: return
        when {
            player.playerError != null -> {
                player.currentMediaItem?.mediaId?.let(app.catalog::forgetStream)
                player.prepare()
                player.play()
            }
            player.playWhenReady && player.playbackState != Player.STATE_ENDED -> player.pause()
            else -> {
                if (player.playbackState == Player.STATE_ENDED) player.seekToDefaultPosition()
                player.play()
            }
        }
    }

    fun previous() { controller?.seekToPrevious() }
    fun next() { controller?.seekToNext() }

    fun jumpTo(index: Int) {
        val player = controller ?: return
        if (index !in 0 until player.mediaItemCount) return
        player.seekToDefaultPosition(index)
        if (player.playbackState == Player.STATE_IDLE) player.prepare()
        player.play()
    }

    fun cycleRepeat() {
        val player = controller ?: return
        player.repeatMode = when (player.repeatMode) {
            Player.REPEAT_MODE_OFF -> Player.REPEAT_MODE_ALL
            Player.REPEAT_MODE_ALL -> Player.REPEAT_MODE_ONE
            else -> Player.REPEAT_MODE_OFF
        }
    }

    fun position(): Long = controller?.currentPosition?.coerceAtLeast(0) ?: 0
    fun duration(): Long = controller?.duration?.coerceAtLeast(0) ?: 0
    fun seekTo(position: Long) { controller?.seekTo(position) }

    fun toggleFavorite(track: Track) {
        favorites = if (favorites.any { it.id == track.id }) {
            favorites.filterNot { it.id == track.id }
        } else {
            listOf(track) + favorites
        }
        library.save("favorites", favorites)
    }

    fun createPlaylist(name: String, firstTrack: Track? = null) {
        val playlist = Playlist(UUID.randomUUID().toString(), name.trim(), listOfNotNull(firstTrack))
        savePlaylists(listOf(playlist) + playlists)
        if (firstTrack != null) message = "Added to ${playlist.name}"
    }

    fun renamePlaylist(id: String, name: String) {
        savePlaylists(playlists.map { if (it.id == id) it.copy(name = name.trim()) else it })
    }

    fun deletePlaylist(id: String) {
        savePlaylists(playlists.filterNot { it.id == id })
    }

    fun addToPlaylist(id: String, track: Track) {
        val playlist = playlists.firstOrNull { it.id == id } ?: return
        if (playlist.tracks.any { it.id == track.id }) return
        savePlaylists(playlists.map {
            if (it.id == id) it.copy(tracks = it.tracks + track) else it
        })
        message = "Added to ${playlist.name}"
    }

    fun removeFromPlaylist(id: String, trackId: String) {
        savePlaylists(playlists.map { playlist ->
            if (playlist.id == id) playlist.copy(tracks = playlist.tracks.filterNot { it.id == trackId })
            else playlist
        })
        message = "Removed from playlist"
    }

    private fun savePlaylists(updated: List<Playlist>) {
        library.savePlaylists(updated)
        playlists = updated
    }

    fun addDownload(track: Track) {
        if (track.localUri != null) return
        val request = DownloadRequest.Builder(track.id, track.uri)
            .setMimeType(MimeTypes.AUDIO_MP4)
            .setData(track.toJson().toString().encodeToByteArray())
            .build()
        try {
            DownloadService.sendAddDownload(app, OfflineService::class.java, request, true)
            message = "Saving for offline listening"
        } catch (error: IllegalStateException) {
            message = "Open Rhythmos to start the download."
        }
    }

    fun removeDownload(track: Track) {
        DownloadService.sendRemoveDownload(app, OfflineService::class.java, track.id, false)
    }

    fun importFiles(uris: List<Uri>) {
        viewModelScope.launch {
            val accepted = withContext(Dispatchers.IO) {
                uris.distinct().mapNotNull { uri ->
                    runCatching {
                        app.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
                        library.readLocalFile(uri)
                    }.getOrNull()
                }
            }
            val newItems = accepted.filter { item -> imported.none { it.localUri == item.localUri } }
            imported = imported + newItems
            library.save("files", imported)
            if (accepted.size < uris.size) message = "Some files could not be added."
        }
    }

    fun clearMessage() { message = null }

    fun refreshProgress() {
        val inProgress = downloads.currentDownloads.associateBy { it.request.id }
        offline = offline.map { item ->
            val download = inProgress[item.track.id]
            if (download != null) item.copy(state = download.state, percent = download.percentDownloaded.toInt()) else item
        }
    }

    private fun showPlayer(player: Player) {
        val track = Track.fromItem(player.currentMediaItem)
        val error = player.playerError
        val watching = Track.isWatching(player.currentMediaItem)
        playback = Playback(
            track = track,
            playing = player.playWhenReady && player.playbackState in Player.STATE_BUFFERING..Player.STATE_READY,
            buffering = player.playbackState == Player.STATE_BUFFERING,
            canGoBack = player.isCommandAvailable(Player.COMMAND_SEEK_TO_PREVIOUS),
            canGoForward = player.hasNextMediaItem(),
            queue = List(player.mediaItemCount) { Track.fromItem(player.getMediaItemAt(it)) }.filterNotNull(),
            queueIndex = player.currentMediaItemIndex,
            repeat = player.repeatMode,
            watching = watching,
            error = when {
                error == null -> null
                watching -> "Video couldn’t play. Switch to audio or try again."
                else -> playbackError(error)
            },
        )
        if (player.isPlaying && track != null && recent.firstOrNull()?.id != track.id) {
            recent = (listOf(track) + recent.filterNot { it.id == track.id }).take(30)
            library.save("recent", recent)
        }
    }

    private fun playbackError(error: PlaybackException): String {
        return if (error.errorCode == PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED) {
            "Check your connection or choose a downloaded track."
        } else {
            "This track is unavailable right now. Tap play to retry."
        }
    }

    private fun readDownloads() {
        if (offlineJob?.isActive == true) {
            refreshAgain = true
            return
        }
        offlineJob = viewModelScope.launch {
            do {
                refreshAgain = false
                offline = withContext(Dispatchers.IO) {
                    val saved = mutableListOf<OfflineTrack>()
                    downloads.downloadIndex.getDownloads().use { cursor ->
                        while (cursor.moveToNext()) {
                            val download = cursor.download
                            val track = runCatching {
                                Track.fromJson(JSONObject(download.request.data.decodeToString()))
                            }.getOrNull() ?: continue
                            saved += OfflineTrack(track, download.state, download.percentDownloaded.toInt())
                        }
                    }
                    saved.asReversed()
                }
            } while (refreshAgain)
            refreshProgress()
        }
    }

    override fun onCleared() {
        downloads.removeListener(downloadListener)
        controller?.removeListener(playerListener)
        MediaController.releaseFuture(controllerFuture)
        super.onCleared()
    }
}
