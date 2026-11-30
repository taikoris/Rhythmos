package com.taikoris.rhythmos

import android.app.Activity
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import androidx.core.content.IntentCompat
import kotlinx.coroutines.Job

class IdentifyService : Service() {
    private val recognition get() = (application as RhythmosApp).recognition
    private val handler = Handler(Looper.getMainLooper())
    private var capture: Job? = null
    private var projection: MediaProjection? = null
    private val projectionCallback = object : MediaProjection.Callback() {
        override fun onStop() {
            capture?.cancel()
        }
    }

    override fun onBind(intent: Intent?) = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == STOP) {
            capture?.cancel()
            stopSelf()
            return START_NOT_STICKY
        }
        if (capture?.isActive == true) return START_NOT_STICKY
        if (intent?.action != AUTO && intent?.action != DEVICE) {
            stopSelf()
            return START_NOT_STICKY
        }
        val deviceAudio = intent.action == DEVICE
        if (deviceAudio && Build.VERSION.SDK_INT < 29) {
            stopSelf()
            return START_NOT_STICKY
        }
        try {
            ServiceCompat.startForeground(
                this, NOTIFICATION_ID, notification(deviceAudio),
                when {
                    deviceAudio && Build.VERSION.SDK_INT >= 29 -> ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION
                    Build.VERSION.SDK_INT >= 30 -> ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
                    else -> 0
                },
            )
            if (deviceAudio) {
                val consent = IntentCompat.getParcelableExtra(intent, CONSENT, Intent::class.java)
                    ?: error("Audio capture permission is missing.")
                projection = getSystemService(MediaProjectionManager::class.java)
                    .getMediaProjection(Activity.RESULT_OK, consent)
                    ?.apply { registerCallback(projectionCallback, handler) }
                    ?: error("Audio capture permission expired.")
            }
            val job = recognition.listenInService(automatic = !deviceAudio, projection = projection)
            capture = job
            if (job == null) {
                stopSelf()
            } else {
                job.invokeOnCompletion {
                    handler.post {
                        if (capture === job) stopSelf()
                    }
                }
            }
        } catch (_: RuntimeException) {
            recognition.showError(if (deviceAudio) "Couldn't start device audio capture. Try sharing audio again."
                else "Couldn't start Auto Identify. Check microphone access and try again.")
            stopSelf()
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        capture?.cancel()
        capture = null
        projection?.let {
            it.unregisterCallback(projectionCallback)
            it.stop()
        }
        projection = null
        super.onDestroy()
    }

    private fun notification(deviceAudio: Boolean): android.app.Notification {
        val manager = getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(NotificationChannel(CHANNEL, getString(R.string.identify_music),
            NotificationManager.IMPORTANCE_LOW))
        val stop = PendingIntent.getService(this, NOTIFICATION_ID,
            Intent(this, IdentifyService::class.java).setAction(STOP), PendingIntent.FLAG_IMMUTABLE)
        return NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_identify)
            .setContentTitle(if (deviceAudio) "Identifying device audio" else "Auto Identify is running")
            .setContentText(if (deviceAudio) "Matching a short audio clip" else "Listening for music through the microphone")
            .setContentIntent(identifyPending(this))
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .addAction(0, "Stop", stop)
            .build()
    }

    companion object {
        private const val NOTIFICATION_ID = 31
        private const val CHANNEL = "song_recognition"
        private const val AUTO = "auto_identify"
        private const val DEVICE = "identify_device_audio"
        private const val STOP = "stop_identifying"
        private const val CONSENT = "device_audio_consent"

        internal fun start(context: Context, consent: Intent? = null) {
            val intent = Intent(context, IdentifyService::class.java).setAction(if (consent == null) AUTO else DEVICE)
            if (consent != null) intent.putExtra(CONSENT, consent)
            ContextCompat.startForegroundService(context, intent)
        }
    }
}
