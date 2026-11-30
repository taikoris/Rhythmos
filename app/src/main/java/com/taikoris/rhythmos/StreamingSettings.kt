@file:androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)

package com.taikoris.rhythmos

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.os.SystemClock
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.media3.exoplayer.upstream.DefaultBandwidthMeter

internal class StreamingSettings(context: Context) {
    private val preferences = context.getSharedPreferences("playback", Context.MODE_PRIVATE)
    private val connectivity = context.getSystemService(ConnectivityManager::class.java)
    val bandwidthMeter = DefaultBandwidthMeter.getSingletonInstance(context)
    private var slowNetwork: Network? = null
    private var preferLowUntil = 0L

    var dataSaver by mutableStateOf(preferences.getBoolean("data_saver", false))
        private set
    var wifiDownloads by mutableStateOf(preferences.getBoolean("wifi_downloads", false))
        private set
    var autoplay by mutableStateOf(preferences.getBoolean("autoplay", true))
        private set
    var onAutoplayChanged: (() -> Unit)? = null

    fun updateDataSaver(enabled: Boolean) {
        dataSaver = enabled
        preferences.edit().putBoolean("data_saver", enabled).apply()
    }

    fun updateWifiDownloads(enabled: Boolean) {
        wifiDownloads = enabled
        preferences.edit().putBoolean("wifi_downloads", enabled).apply()
    }

    fun updateAutoplay(enabled: Boolean) {
        autoplay = enabled
        preferences.edit().putBoolean("autoplay", enabled).apply()
        onAutoplayChanged?.invoke()
    }

    fun preferLowAudio(): Boolean {
        if (dataSaver) return true
        val active = connectivity?.activeNetwork ?: return false
        return estimatedBitsPerSecond() < 360_000 ||
            (active == slowNetwork && SystemClock.elapsedRealtime() < preferLowUntil)
    }

    fun rememberSlowAudio() {
        slowNetwork = connectivity?.activeNetwork
        preferLowUntil = SystemClock.elapsedRealtime() + 60_000L
    }

    fun videoHeight(): Int {
        val bandwidth = estimatedBitsPerSecond()
        return when {
            bandwidth < 250_000 -> 144
            preferLowAudio() || bandwidth < 650_000 -> 240
            bandwidth < 1_500_000 -> 360
            bandwidth < 3_500_000 -> 480
            else -> 720
        }
    }

    private fun estimatedBitsPerSecond(): Long {
        val advertised = connectivity?.let { it.getNetworkCapabilities(it.activeNetwork) }
            ?.linkDownstreamBandwidthKbps?.takeIf { it > 0 }?.times(1_000L) ?: Long.MAX_VALUE
        return minOf(advertised, bandwidthMeter.bitrateEstimate)
    }
}
