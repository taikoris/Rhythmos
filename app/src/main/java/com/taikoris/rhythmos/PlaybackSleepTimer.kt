package com.taikoris.rhythmos

import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.setValue
import androidx.media3.common.Player

internal class PlaybackSleepTimer {
    var deadline by mutableLongStateOf(0L)
        private set
    private val handler = Handler(Looper.getMainLooper())
    private var player: Player? = null
    private val checkDeadline = Runnable { scheduleOrPause() }
    private val listener = object : Player.Listener {
        override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
            if (playWhenReady) scheduleOrPause()
        }
    }

    fun attach(player: Player) {
        this.player = player
        player.addListener(listener)
    }

    fun detach() {
        player?.removeListener(listener)
        player = null
        cancel()
    }

    fun start(minutes: Int) {
        if (player == null || minutes !in 1..180) return
        deadline = SystemClock.elapsedRealtime() + minutes * 60_000L
        scheduleOrPause()
    }

    fun cancel() {
        deadline = 0L
        handler.removeCallbacks(checkDeadline)
    }

    private fun scheduleOrPause() {
        if (deadline == 0L) return
        handler.removeCallbacks(checkDeadline)
        val remaining = deadline - SystemClock.elapsedRealtime()
        if (remaining > 0) {
            handler.postDelayed(checkDeadline, remaining)
        } else {
            cancel()
            player?.pause()
        }
    }
}
