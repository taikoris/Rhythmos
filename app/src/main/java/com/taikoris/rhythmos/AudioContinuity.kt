@file:androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)

package com.taikoris.rhythmos

import android.net.ConnectivityManager
import android.net.Network
import android.os.Handler
import android.os.SystemClock
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.datasource.HttpDataSource
import androidx.media3.exoplayer.upstream.DefaultLoadErrorHandlingPolicy
import androidx.media3.exoplayer.upstream.LoadErrorHandlingPolicy

internal class AudioContinuity(private val app: RhythmosApp, private val player: Player) : Player.Listener {
    private val handler = Handler(player.applicationLooper)
    private val connectivity = app.getSystemService(ConnectivityManager::class.java)
    private var closed = false
    private var currentItem: MediaItem? = null
    private var currentTrack: Track? = null
    private var bufferingSince = 0L
    private val review = Runnable { inspectPlayback() }
    private val callback = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) {
            handler.post {
                if (closed || !player.playWhenReady) return@post
                val failure = player.playerError?.errorCode
                if (failure == PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED ||
                    failure == PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT
                ) {
                    Track.fromItem(player.currentMediaItem)?.youtubeVideoId?.let { id ->
                        app.catalog.forgetStream(id)
                        player.prepare()
                    }
                }
            }
        }
    }
    private val registered = runCatching {
        connectivity?.registerDefaultNetworkCallback(callback)
        connectivity != null
    }.getOrDefault(false)

    init {
        player.addListener(this)
        handler.post(review)
    }

    override fun onEvents(player: Player, events: Player.Events) {
        handler.removeCallbacks(review)
        handler.post(review)
    }

    private fun inspectPlayback() {
        val item = player.currentMediaItem
        if (item != currentItem) {
            currentItem = item
            currentTrack = Track.fromItem(item)
            bufferingSince = 0L
        }
        val state = player.playbackState
        val track = currentTrack
        if (item == null || track?.youtubeVideoId == null ||
            !player.playWhenReady || state !in Player.STATE_BUFFERING..Player.STATE_READY
        ) {
            app.setAudioPriority(false)
            bufferingSince = 0L
            return
        }

        val position = player.currentPosition.coerceAtLeast(0)
        val buffered = player.bufferedPosition
        val fullyBuffered = player.duration > 0 && buffered >= player.duration - 250
        val needsBuffer = state == Player.STATE_BUFFERING || (!fullyBuffered && buffered - position < 6_000)
        app.setAudioPriority(needsBuffer)
        if (state == Player.STATE_BUFFERING) {
            val now = SystemClock.elapsedRealtime()
            if (bufferingSince == 0L) bufferingSince = now
            val patience = if (position > 500) 2_500 else 4_500
            if (now - bufferingSince >= patience && connectivity?.activeNetwork != null &&
                !item.isLowAudio() && app.catalog.hasLowerAudio(track.id)
            ) {
                app.streamingSettings.rememberSlowAudio()
                val index = player.currentMediaItemIndex
                player.replaceMediaItem(index, item.withAudioQuality(track, low = true))
                player.seekTo(index, position)
                bufferingSince = 0L
            }
        } else {
            bufferingSince = 0L
            updateUpcomingQuality()
        }
        handler.removeCallbacks(review)
        handler.postDelayed(review, 750L)
    }

    private fun updateUpcomingQuality() {
        val index = player.nextMediaItemIndex
        if (index !in 0 until player.mediaItemCount || index == player.currentMediaItemIndex) return
        val item = player.getMediaItemAt(index)
        val low = app.streamingSettings.preferLowAudio()
        if (item.isLowAudio() == low) return
        val track = Track.fromItem(item)?.takeIf { it.youtubeVideoId != null } ?: return
        player.replaceMediaItem(index, item.withAudioQuality(track, low))
    }

    private fun MediaItem.isLowAudio() = localConfiguration?.uri?.lastPathSegment?.endsWith(".low.m4a") == true

    private fun MediaItem.withAudioQuality(track: Track, low: Boolean) = buildUpon()
        .setUri(track.audioUri(low)).setMimeType(if (low) null else MimeTypes.AUDIO_MP4).build()

    fun close() {
        closed = true
        if (registered) connectivity?.unregisterNetworkCallback(callback)
        handler.removeCallbacksAndMessages(null)
        player.removeListener(this)
        app.setAudioPriority(false)
    }
}

internal class AudioLoadErrorPolicy(private val catalog: MusicCatalog) : DefaultLoadErrorHandlingPolicy(5) {
    override fun getRetryDelayMsFor(info: LoadErrorHandlingPolicy.LoadErrorInfo): Long {
        val delay = super.getRetryDelayMsFor(info)
        val uri = info.loadEventInfo.dataSpec.uri
        if (delay == C.TIME_UNSET || uri.host != Track.STREAM_HOST) return delay
        val status = (info.exception as? HttpDataSource.InvalidResponseCodeException)?.responseCode
        if (status in listOf(403, 404, 410) && info.errorCount == 1) {
            val id = uri.lastPathSegment.orEmpty().substringBefore('.')
            if (VideoId.matches(id)) catalog.forgetStream(id)
        }
        return if (status == 429) maxOf(delay, 2_000L) else minOf(delay, 1_500L)
    }
}
