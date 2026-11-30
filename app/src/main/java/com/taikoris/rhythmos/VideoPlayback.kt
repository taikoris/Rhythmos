@file:androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)

package com.taikoris.rhythmos

import android.os.SystemClock
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import kotlin.math.abs

internal enum class VideoStatus { AudioPriority, Loading, Visible, Unavailable }

/** A muted foreground player that follows the persistent audio session's position. */
internal class VideoPlayback(private val app: RhythmosApp, private val audio: Player, private val track: Track) {
    val player: ExoPlayer = ExoPlayer.Builder(app, DefaultRenderersFactory(app).setEnableDecoderFallback(true))
        .setMediaSourceFactory(app.videoSourceFactory())
        .setBandwidthMeter(app.streamingSettings.bandwidthMeter)
        .setLoadControl(
            DefaultLoadControl.Builder()
                .setBufferDurationsMsForStreaming(1_800, 6_000, 500, 1_200)
                .setPrioritizeTimeOverSizeThresholdsForStreaming(true)
                .build(),
        )
        .build().apply {
            volume = 0f
            trackSelectionParameters = trackSelectionParameters.buildUpon()
                .setTrackTypeDisabled(C.TRACK_TYPE_AUDIO, true).build()
        }
    var status by mutableStateOf(VideoStatus.AudioPriority)
        private set
    private var height = app.streamingSettings.videoHeight()
    private var heightLimit = 720
    private var startAfter = 0L
    private var loaded = false
    private var hasFrame = false
    private var loadingSince = 0L
    private var seekLead = 1_800L
    private var catchUpAttempts = 0
    private var syncRequested = false

    private val audioListener = object : Player.Listener {
        override fun onPositionDiscontinuity(old: Player.PositionInfo, new: Player.PositionInfo, reason: Int) {
            syncRequested = true
            update()
        }

        override fun onIsPlayingChanged(isPlaying: Boolean) {
            if (!isPlaying) player.pause()
            update()
        }

        override fun onPlaybackParametersChanged(playbackParameters: PlaybackParameters) = update()
    }

    init {
        audio.addListener(audioListener)
        player.addListener(object : Player.Listener {
            override fun onRenderedFirstFrame() {
                hasFrame = true
            }
        })
    }

    fun update() {
        if (audio.currentMediaItem?.mediaId != track.id) {
            player.pause()
            return
        }
        if (status == VideoStatus.Unavailable) return

        val position = audio.currentPosition.coerceAtLeast(0)
        val buffered = audio.bufferedPosition
        val remainingBuffer = (buffered - position).coerceAtLeast(0) / audio.playbackParameters.speed
        val fullyBuffered = audio.duration > 0 && buffered >= audio.duration - 250
        val needsAudioBuffer = audio.playWhenReady &&
            (audio.playbackState == Player.STATE_BUFFERING ||
                (!fullyBuffered && remainingBuffer < if (loaded) 5_000 else 12_000))
        val now = SystemClock.elapsedRealtime()
        if (needsAudioBuffer || audio.playbackState == Player.STATE_IDLE) {
            if (loaded) {
                heightLimit = lowerHeight(height)
                startAfter = now + 4_000L
                stopVideo()
            }
            status = VideoStatus.AudioPriority
            return
        }

        if (!loaded) {
            if (now < startAfter) return
            height = minOf(heightLimit, app.streamingSettings.videoHeight())
            prepareVideo(targetPosition(position), now)
            return
        }
        if (player.playerError != null) {
            unavailable()
            return
        }
        if (syncRequested) {
            catchUpAttempts = 0
            seekVideo(targetPosition(position), now)
            return
        }
        if (player.playbackState == Player.STATE_BUFFERING) {
            player.pause()
            if (loadingSince == 0L) loadingSince = now
            if (now - loadingSince > 4_000 && height > 144) {
                lowerQuality(position, now)
            } else if (now - loadingSince > 12_000) {
                unavailable()
            }
            return
        }
        if (player.playbackState == Player.STATE_ENDED) return
        if (player.playbackState != Player.STATE_READY) return
        if (loadingSince != 0L) {
            seekLead = (now - loadingSince + 400).coerceIn(1_200, 5_000)
            loadingSince = 0
        }

        val drift = player.currentPosition - position
        if (audio.isPlaying && drift < -1_200) {
            when {
                catchUpAttempts < 2 -> {
                    catchUpAttempts++
                    seekVideo(targetPosition(position), now)
                }
                height > 144 -> lowerQuality(position, now)
                else -> unavailable()
            }
            return
        }
        if (!audio.isPlaying && abs(drift) > 700) {
            seekVideo(position, now)
            return
        }
        // Start ahead so that buffering never forces us to chase the moving audio clock.
        val waitForAudio = drift > if (player.playWhenReady) 700 else 300
        val speed = audio.playbackParameters.speed * when {
            drift > 150 -> .95f
            drift < -150 -> 1.15f
            else -> 1f
        }
        if (player.playbackParameters.speed != speed) player.setPlaybackSpeed(speed)
        player.playWhenReady = audio.isPlaying && !waitForAudio
        status = if (hasFrame && abs(drift) <= 700) VideoStatus.Visible else VideoStatus.Loading
        if (status == VideoStatus.Visible) catchUpAttempts = 0
    }

    fun retry() {
        startAfter = 0L
        status = VideoStatus.AudioPriority
        update()
    }

    fun release() {
        audio.removeListener(audioListener)
        player.release()
    }

    private fun prepareVideo(position: Long, now: Long) {
        player.pause()
        player.setMediaItem(
            MediaItem.Builder().setUri(track.videoUri(height)).setMimeType(MimeTypes.VIDEO_MP4).build(),
            position,
        )
        player.prepare()
        loaded = true
        hasFrame = false
        loadingSince = now
        syncRequested = false
        status = VideoStatus.Loading
    }

    private fun seekVideo(position: Long, now: Long) {
        player.pause()
        player.seekTo(position)
        loadingSince = now
        syncRequested = false
        status = VideoStatus.Loading
    }

    private fun targetPosition(position: Long): Long {
        if (!audio.isPlaying) return position
        val duration = audio.duration
        val ahead = position + (seekLead * audio.playbackParameters.speed).toLong()
        return if (duration > position) minOf(ahead, duration - 1) else position
    }

    private fun lowerQuality(position: Long, now: Long) {
        height = lowerHeight(height)
        heightLimit = height
        catchUpAttempts = 0
        prepareVideo(targetPosition(position), now)
    }

    private fun unavailable() {
        stopVideo()
        status = VideoStatus.Unavailable
    }

    private fun stopVideo() {
        player.stop()
        player.clearMediaItems()
        loaded = false
        hasFrame = false
    }

    private fun lowerHeight(height: Int) = when {
        height > 480 -> 480
        height > 360 -> 360
        height > 240 -> 240
        else -> 144
    }
}
