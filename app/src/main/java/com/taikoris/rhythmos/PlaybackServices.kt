@file:androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)

package com.taikoris.rhythmos

import android.app.Application
import android.app.Notification
import android.app.PendingIntent
import android.content.Intent
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.database.StandaloneDatabaseProvider
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.datasource.ResolvingDataSource
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.datasource.cache.NoOpCacheEvictor
import androidx.media3.datasource.cache.SimpleCache
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.drm.DrmSessionManagerProvider
import androidx.media3.exoplayer.offline.Download
import androidx.media3.exoplayer.offline.DownloadManager
import androidx.media3.exoplayer.offline.DownloadNotificationHelper
import androidx.media3.exoplayer.offline.DownloadService
import androidx.media3.exoplayer.scheduler.Scheduler
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.source.MergingMediaSource
import androidx.media3.exoplayer.upstream.LoadErrorHandlingPolicy
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import java.io.File
import java.util.concurrent.Executors

class RhythmosApp : Application() {
    internal val catalog = MusicCatalog()
    internal val sleepTimer by lazy { PlaybackSleepTimer() }
    private val database by lazy { StandaloneDatabaseProvider(this) }
    private val offlineCache by lazy {
        SimpleCache(File(filesDir, "music"), NoOpCacheEvictor(), database)
    }
    private val audioUpstream by lazy {
        val network = DefaultHttpDataSource.Factory()
            .setUserAgent(MusicCatalog.AUDIO_UA)
            .setConnectTimeoutMs(12_000)
            .setReadTimeoutMs(15_000)
        val upstream = DefaultDataSource.Factory(this, network)
        ResolvingDataSource.Factory(upstream) { spec ->
            if (spec.uri.host != Track.STREAM_HOST) spec
            else {
                val file = spec.uri.lastPathSegment.orEmpty()
                spec.withUri(catalog.streamUri(file.substringBeforeLast('.'), file.endsWith(".mp4")))
            }
        }
    }
    internal val downloads by lazy {
        DownloadManager(
            this, database, offlineCache, audioUpstream,
            Executors.newFixedThreadPool(2),
        ).apply {
            maxParallelDownloads = 2
            resumeDownloads()
        }
    }

    internal fun mediaSourceFactory() = CatalogMediaSourceFactory(DefaultMediaSourceFactory(
        CacheDataSource.Factory()
            .setCache(offlineCache)
            .setCacheWriteDataSinkFactory(null)
            .setUpstreamDataSourceFactory(audioUpstream)
            .setFlags(CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR)
    ))
}

internal class CatalogMediaSourceFactory(private val delegate: DefaultMediaSourceFactory) : MediaSource.Factory {
    override fun createMediaSource(mediaItem: MediaItem): MediaSource {
        val audio = delegate.createMediaSource(mediaItem)
        if (!Track.isWatching(mediaItem)) return audio
        val track = Track.fromItem(mediaItem)?.takeIf {
            it.localUri == null && VideoId.matches(it.id) && mediaItem.localConfiguration?.uri == it.watchUri
        } ?: return audio
        val video = mediaItem.buildUpon()
            .setUri(track.videoUri)
            .setCustomCacheKey(null)
            .setMimeType(MimeTypes.VIDEO_MP4)
            .build()
        return MergingMediaSource(true, true, audio, delegate.createMediaSource(video))
    }

    override fun getSupportedTypes(): IntArray = delegate.supportedTypes

    override fun setDrmSessionManagerProvider(provider: DrmSessionManagerProvider): MediaSource.Factory =
        apply { delegate.setDrmSessionManagerProvider(provider) }

    override fun setLoadErrorHandlingPolicy(policy: LoadErrorHandlingPolicy): MediaSource.Factory =
        apply { delegate.setLoadErrorHandlingPolicy(policy) }
}

class PlaybackService : MediaSessionService() {
    private var session: MediaSession? = null

    override fun onCreate() {
        super.onCreate()
        val app = application as RhythmosApp
        val player = ExoPlayer.Builder(this)
            .setMediaSourceFactory(app.mediaSourceFactory())
            .setAudioAttributes(
                AudioAttributes.Builder().setUsage(C.USAGE_MEDIA)
                    .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC).build(),
                true,
            )
            .setHandleAudioBecomingNoisy(true)
            .setWakeMode(C.WAKE_MODE_NETWORK)
            .build()
        app.sleepTimer.attach(player)
        val openApp = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java).putExtra(OPEN_PLAYER, true),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        session = MediaSession.Builder(this, player)
            .setSessionActivity(openApp)
            .setCallback(object : MediaSession.Callback {
                override fun onAddMediaItems(
                    mediaSession: MediaSession,
                    controller: MediaSession.ControllerInfo,
                    mediaItems: MutableList<MediaItem>,
                ): ListenableFuture<MutableList<MediaItem>> {
                    return Futures.immediateFuture(
                        if (controller.isTrusted || controller.packageName == packageName) mediaItems
                        else mutableListOf()
                    )
                }
            })
            .build()
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? = session

    override fun onDestroy() {
        (application as RhythmosApp).sleepTimer.detach()
        session?.let {
            it.player.release()
            it.release()
        }
        session = null
        super.onDestroy()
    }

    companion object {
        const val OPEN_PLAYER = "open_player"
    }
}

class OfflineService : DownloadService(
    10, DEFAULT_FOREGROUND_NOTIFICATION_UPDATE_INTERVAL, "offline_music",
    R.string.download_channel, R.string.download_channel_description,
) {
    override fun getDownloadManager(): DownloadManager = (application as RhythmosApp).downloads
    override fun getScheduler(): Scheduler? = null

    override fun getForegroundNotification(downloads: MutableList<Download>, notMetRequirements: Int): Notification {
        val openApp = PendingIntent.getActivity(
            this, 1, Intent(this, MainActivity::class.java).putExtra(OPEN_DOWNLOADS, true),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        return DownloadNotificationHelper(this, "offline_music")
            .buildProgressNotification(this, R.drawable.ic_download, openApp, null, downloads, notMetRequirements)
    }

    companion object {
        const val OPEN_DOWNLOADS = "open_downloads"
    }
}
