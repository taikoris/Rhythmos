@file:androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)

package com.taikoris.rhythmos

import android.content.Context
import android.os.Handler
import androidx.media3.common.Player
import androidx.media3.common.Timeline
import org.json.JSONArray
import org.json.JSONObject

internal val PLAYBACK_SPEEDS = listOf(.5f, .75f, 1f, 1.25f, 1.5f, 2f)

internal class PlaybackResume(context: Context, private val player: Player, private val quality: StreamingSettings) : Player.Listener {
    private val preferences = context.getSharedPreferences("playback_resume", Context.MODE_PRIVATE)
    private val handler = Handler(player.applicationLooper)
    private var queue: String? = null
    private var queueChanged = true
    private val checkpoint = object : Runnable {
        override fun run() {
            save()
            if (player.isPlaying) handler.postDelayed(this, CHECKPOINT_INTERVAL_MS)
        }
    }

    init {
        restore()
        player.addListener(this)
    }

    private fun restore() {
        val speed = preferences.getFloat("speed", 1f)
        if (speed in PLAYBACK_SPEEDS) player.setPlaybackSpeed(speed)
        val snapshot = runCatching {
            val serialized = preferences.getString("queue", null) ?: return
            val index = preferences.getInt("index", 0)
            val duration = preferences.getLong("duration", 0)
            val items = JSONArray(serialized).objects().mapIndexed { itemIndex, entry ->
                val item = Track.fromJson(entry.getJSONObject("track")).mediaItem(
                    quality.dataSaver || quality.allowsLowerAudio && entry.optBoolean("lowBandwidth"),
                    entry.optJSONObject("page")?.let(QueuePage::fromJson),
                    entry.optBoolean("autoplay"),
                )
                if (itemIndex == index && duration > 0) {
                    item.buildUpon().setMediaMetadata(item.mediaMetadata.buildUpon().setDurationMs(duration).build()).build()
                } else item
            }.toList()
            if (index !in items.indices) return
            items to index
        }.getOrNull() ?: return
        player.setMediaItems(snapshot.first, snapshot.second, preferences.getLong("position", 0).coerceAtLeast(0))
        player.repeatMode = preferences.getInt("repeat", Player.REPEAT_MODE_OFF)
            .takeIf { it in Player.REPEAT_MODE_OFF..Player.REPEAT_MODE_ALL } ?: Player.REPEAT_MODE_OFF
    }

    override fun onTimelineChanged(timeline: Timeline, reason: Int) {
        if (reason == Player.TIMELINE_CHANGE_REASON_PLAYLIST_CHANGED) queueChanged = true
    }

    override fun onEvents(player: Player, events: Player.Events) {
        if (queueChanged || events.containsAny(
                Player.EVENT_MEDIA_ITEM_TRANSITION, Player.EVENT_POSITION_DISCONTINUITY,
                Player.EVENT_PLAY_WHEN_READY_CHANGED, Player.EVENT_IS_PLAYING_CHANGED,
                Player.EVENT_REPEAT_MODE_CHANGED, Player.EVENT_PLAYBACK_STATE_CHANGED,
                Player.EVENT_PLAYBACK_PARAMETERS_CHANGED,
            )
        ) save()
        if (events.contains(Player.EVENT_IS_PLAYING_CHANGED)) {
            handler.removeCallbacks(checkpoint)
            if (player.isPlaying) handler.postDelayed(checkpoint, CHECKPOINT_INTERVAL_MS)
        }
    }

    private fun serializeQueue(): String? {
        if (player.mediaItemCount == 0) return null
        val items = JSONArray()
        for (index in 0 until player.mediaItemCount) {
            val item = player.getMediaItemAt(index)
            val track = Track.fromItem(item) ?: return null
            val lowBandwidth = track.localUri == null &&
                item.localConfiguration?.uri?.lastPathSegment?.endsWith(".low.m4a") == true
            items.put(JSONObject().put("track", track.toJson()).put("lowBandwidth", lowBandwidth)
                .put("page", item.queuePage()?.toJson()).put("autoplay", item.isAutoplay()))
        }
        return items.toString()
    }

    private fun save() {
        if (queueChanged) {
            queue = serializeQueue()
            queueChanged = false
        }
        preferences.edit()
            .putString("queue", queue)
            .putInt("index", player.currentMediaItemIndex)
            .putLong("position", player.currentPosition.coerceAtLeast(0))
            .putLong("duration", player.knownTrackDuration())
            .putInt("repeat", player.repeatMode)
            .putFloat("speed", player.playbackParameters.speed)
            .apply()
    }

    fun close() {
        handler.removeCallbacks(checkpoint)
        player.removeListener(this)
        save()
    }

    private companion object {
        const val CHECKPOINT_INTERVAL_MS = 5_000L
    }
}

internal fun Player.knownTrackDuration(): Long =
    duration.takeIf { it > 0 } ?: currentMediaItem?.mediaMetadata?.durationMs ?: 0L
