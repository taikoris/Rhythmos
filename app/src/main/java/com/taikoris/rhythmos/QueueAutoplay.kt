@file:androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)

package com.taikoris.rhythmos

import android.net.ConnectivityManager
import android.os.Handler
import android.os.Bundle
import android.os.SystemClock
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import java.io.IOException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject

internal const val QUEUE_PAGE_EXTRA = "com.taikoris.rhythmos.QUEUE_PAGE"
internal const val AUTOPLAY_EXTRA = "com.taikoris.rhythmos.AUTOPLAY"

internal data class QueuePage(val group: CatalogGroup, val cursor: String) {
    fun toJson() = JSONObject().put("id", group.id).put("title", group.title)
        .put("params", group.params).put("cursor", cursor)

    companion object {
        fun fromJson(json: JSONObject) = QueuePage(
            CatalogGroup(json.getString("id"), json.getString("title"), "", null,
                json.optString("params").ifBlank { null }),
            json.getString("cursor"),
        )
    }
}

internal fun MediaItem.queuePage(): QueuePage? = mediaMetadata.extras?.getString(QUEUE_PAGE_EXTRA)?.let {
    runCatching { QueuePage.fromJson(JSONObject(it)) }.getOrNull()
}

internal fun MediaItem.isAutoplay() = mediaMetadata.extras?.getBoolean(AUTOPLAY_EXTRA) == true

internal fun MediaItem.withQueuePage(page: QueuePage?): MediaItem {
    val extras = Bundle(mediaMetadata.extras ?: Bundle()).apply {
        if (page == null) remove(QUEUE_PAGE_EXTRA)
        else putString(QUEUE_PAGE_EXTRA, page.toJson().toString())
    }
    return buildUpon().setMediaMetadata(mediaMetadata.buildUpon().setExtras(extras).build()).build()
}

internal class QueueAutoplay(private val app: RhythmosApp, private val player: Player) : Player.Listener {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val handler = Handler(player.applicationLooper)
    private val connection = app.getSystemService(ConnectivityManager::class.java)
    private val review = Runnable { inspect() }
    private var fetching: Job? = null
    private var tail: Tail? = null
    private var attempts = 0
    private var retryAt = 0L
    private var closed = false

    init {
        player.addListener(this)
        app.streamingSettings.onAutoplayChanged = { schedule(0) }
    }

    override fun onEvents(player: Player, events: Player.Events) = schedule(0)

    private fun schedule(delay: Long) {
        if (closed) return
        handler.removeCallbacks(review)
        handler.postDelayed(review, delay)
    }

    private fun inspect() {
        if (!app.streamingSettings.autoplay || player.repeatMode != Player.REPEAT_MODE_OFF) {
            for (index in player.mediaItemCount - 1 downTo player.currentMediaItemIndex + 1) {
                if (player.getMediaItemAt(index).isAutoplay()) player.removeMediaItem(index)
            }
        }
        if (!player.playWhenReady || player.playerError != null || player.playbackState == Player.STATE_IDLE ||
            player.repeatMode == Player.REPEAT_MODE_ONE
        ) return
        val ended = player.playbackState == Player.STATE_ENDED
        if (player.currentMediaItemIndex < player.mediaItemCount - 1) return
        val timeRemaining = (player.duration - player.currentPosition) / player.playbackParameters.speed
        if (!ended && (player.duration <= 0 || timeRemaining > 35_000)) {
            schedule(1_500)
            return
        }
        val current = snapshot() ?: return
        if (tail != current) {
            tail = current
            attempts = 0
            retryAt = 0L
        }
        if (current.page == null && (!app.streamingSettings.autoplay || player.repeatMode != Player.REPEAT_MODE_OFF)) return
        if (fetching?.isActive == true || attempts >= 2) return
        if (connection?.activeNetwork == null) {
            if (!ended) schedule(4_000)
            return
        }
        val remaining = retryAt - SystemClock.elapsedRealtime()
        if (remaining > 0) {
            schedule(remaining)
            return
        }

        val tracks = List(current.count) { Track.fromItem(player.getMediaItemAt(it)) }.filterNotNull()
        val seeds = tracks.asReversed().filter { it.youtubeVideoId != null }.distinctBy(Track::id).take(3)
        if (current.page == null && seeds.isEmpty()) return
        val existing = tracks.map(Track::id).toSet()
        attempts++
        fetching = scope.launch {
            try {
                val batch = withContext(Dispatchers.IO) {
                    current.page?.let { page ->
                        app.catalog.followCollection(page, existing)
                    } ?: CatalogPage(
                        seeds.firstNotNullOfOrNull { seed ->
                            app.catalog.radio(seed).filter { it.id !in existing }.take(6).takeIf { it.isNotEmpty() }
                        }.orEmpty(), null,
                    )
                }
                if (snapshot() != current) return@launch
                if (!player.playWhenReady || player.repeatMode == Player.REPEAT_MODE_ONE ||
                    (current.page == null && (!app.streamingSettings.autoplay || player.repeatMode != Player.REPEAT_MODE_OFF))
                ) {
                    attempts--
                    return@launch
                }
                val nextPage = current.page?.let { source -> batch.next?.let { QueuePage(source.group, it) } }
                val low = app.streamingSettings.preferLowAudio()
                val suggestions = current.page == null
                val items = batch.items.mapIndexed { index, track ->
                    track.mediaItem(low, nextPage.takeIf { index == batch.items.lastIndex }, suggestions)
                }
                if (items.isNotEmpty()) {
                    val wasEnded = player.playbackState == Player.STATE_ENDED
                    clearPage(current.pageIndex)
                    player.addMediaItems(items)
                    if (wasEnded) player.seekToDefaultPosition(current.count)
                    if (suggestions) trimPlayedSuggestions()
                } else if (current.page != null && nextPage == null) {
                    clearPage(current.pageIndex)
                } else {
                    attempts = 2
                }
            } catch (_: IOException) {
                retryAt = SystemClock.elapsedRealtime() + 5_000L
            } finally {
                schedule(0)
            }
        }
    }

    private fun trimPlayedSuggestions() {
        val cutoff = player.currentMediaItemIndex - 50
        for (index in cutoff downTo 0) {
            if (player.getMediaItemAt(index).isAutoplay()) player.removeMediaItem(index)
        }
    }

    private fun snapshot(): Tail? {
        val count = player.mediaItemCount
        if (count == 0) return null
        val last = player.getMediaItemAt(count - 1)
        for (index in count - 1 downTo 0) {
            val page = player.getMediaItemAt(index).queuePage()
            if (page != null) return Tail(count, Track.queueKey(last) ?: last.mediaId, index, page)
        }
        return Tail(count, Track.queueKey(last) ?: last.mediaId, -1, null)
    }

    private fun clearPage(index: Int) {
        if (index < 0) return
        player.replaceMediaItem(index, player.getMediaItemAt(index).withQueuePage(null))
    }

    fun close() {
        closed = true
        app.streamingSettings.onAutoplayChanged = null
        scope.cancel()
        player.removeListener(this)
        handler.removeCallbacks(review)
    }

    private data class Tail(val count: Int, val id: String, val pageIndex: Int, val page: QueuePage?)
}
