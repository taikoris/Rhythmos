@file:androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)

package com.taikoris.rhythmos

import android.net.Uri
import androidx.media3.common.C
import androidx.media3.common.util.RunnableFutureTask
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.HttpDataSource
import androidx.media3.datasource.cache.Cache
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.datasource.cache.CacheWriter
import androidx.media3.datasource.cache.ContentMetadata
import androidx.media3.datasource.cache.ContentMetadataMutations
import androidx.media3.exoplayer.offline.DownloadRequest
import androidx.media3.exoplayer.offline.Downloader
import java.io.IOException
import java.io.InterruptedIOException
import java.util.concurrent.ExecutionException
import java.util.concurrent.Executor
import okhttp3.Call
import okhttp3.OkHttpClient
import okhttp3.Request

/** Fills disjoint spans of the same Media3 cache entry when the origin supports byte ranges. */
internal class AudioDownloader(
    private val request: DownloadRequest,
    private val cache: Cache,
    private val upstream: CacheDataSource.Factory,
    private val http: HttpDataSource.Factory,
    private val probeClient: OkHttpClient,
    private val executor: Executor,
    private val parallelAllowed: () -> Boolean,
    private val resolve: (Uri) -> Uri,
    private val refreshStream: (String) -> Unit,
    private val savedAudio: SavedAudio,
) : Downloader {
    private val key = request.customCacheKey ?: request.uri.toString()
    @Volatile private var cancelled = false
    @Volatile private var probe: Call? = null
    @Volatile private var writers = emptyList<CacheWriter>()

    override fun download(listener: Downloader.ProgressListener?) {
        checkCancellation()
        if (savedAudio.find(request.id) != null) return
        try {
            downloadToCache(listener)
        } catch (error: HttpDataSource.InvalidResponseCodeException) {
            if (error.responseCode == 403 || error.responseCode == 410) refreshStream(request.id)
            throw error
        }
        checkCancellation()
        savedAudio.publishCached(request, cache, ::checkCancellation)
    }

    private fun downloadToCache(listener: Downloader.ProgressListener?) {
        val cachedLength = savedAudio.cachedLength(request, cache)
        if (cachedLength > 0) {
            report(listener, cachedLength, cachedLength)
            return
        }
        if (parallelAllowed()) {
            try {
                val uri = resolve(request.uri)
                val size = uri.getQueryParameter("clen")?.toLongOrNull()
                if (size == null || size >= MIN_PARALLEL_BYTES) {
                    val length = rangeLength(uri)
                    if (length != null && downloadRanges(uri, length, listener)) return
                }
            } catch (_: IOException) {
                // A sequential transfer can reuse any spans that have already been saved.
            }
        }
        val writer = writer(upstream, request.uri, 0, C.LENGTH_UNSET.toLong()) { length, bytes, _ ->
            report(listener, length, bytes)
        }
        writers = listOf(writer)
        try {
            checkCancellation()
            writer.cache()
        } finally {
            writers = emptyList()
        }
    }

    private fun rangeLength(uri: Uri): Long? {
        val call = probeClient.newCall(Request.Builder().url(uri.toString())
            .header("User-Agent", MusicCatalog.AUDIO_UA)
            .header("Accept-Encoding", "identity")
            .header("Range", "bytes=0-0").build())
        probe = call
        try {
            checkCancellation()
            return call.execute().use { response ->
                if (response.code != 206) return@use null
                response.header("Content-Range")?.takeIf { it.startsWith("bytes 0-0/") }
                    ?.substringAfter('/')?.toLongOrNull()?.takeIf { it >= MIN_PARALLEL_BYTES }
            }
        } finally {
            probe = null
        }
    }

    private fun downloadRanges(uri: Uri, length: Long, listener: Downloader.ProgressListener?): Boolean {
        val knownLength = ContentMetadata.getContentLength(cache.getContentMetadata(key))
        if (knownLength != C.LENGTH_UNSET.toLong() && knownLength != length) return false
        cache.applyContentMetadataMutations(key, ContentMetadataMutations().also {
            ContentMetadataMutations.setContentLength(it, length)
        })
        val ranged = CacheDataSource.Factory().setCache(cache)
            .setUpstreamDataSourceFactory { StrictRangeSource(http.createDataSource(), length) }
        val midpoint = length / 2
        val progress = longArrayOf(
            cache.getCachedBytes(key, 0, midpoint),
            cache.getCachedBytes(key, midpoint, length - midpoint),
        )
        fun part(index: Int, start: Long, size: Long) = writer(ranged, uri, start, size) { _, bytes, _ ->
            synchronized(progress) {
                progress[index] = bytes
                report(listener, length, progress.sum())
            }
        }
        val first = part(0, 0, midpoint)
        val second = part(1, midpoint, length - midpoint)
        val task = object : RunnableFutureTask<Unit, IOException>() {
            override fun doWork() = second.cache()
            override fun cancelWork() = second.cancel()
        }
        writers = listOf(first, second)
        try {
            checkCancellation()
            executor.execute(task)
            first.cache()
            try {
                task.get()
            } catch (failure: ExecutionException) {
                throw failure.cause ?: failure
            }
            return cache.isCached(key, 0, length)
        } finally {
            task.cancel(true)
            task.blockUntilFinished()
            writers = emptyList()
        }
    }

    private fun writer(
        factory: CacheDataSource.Factory,
        uri: Uri,
        offset: Long,
        length: Long,
        listener: CacheWriter.ProgressListener,
    ): CacheWriter {
        val spec = DataSpec.Builder().setUri(uri).setKey(key).setPosition(offset).setLength(length)
            .setFlags(DataSpec.FLAG_ALLOW_CACHE_FRAGMENTATION).build()
        return CacheWriter(factory.createDataSourceForDownloading(), spec, null, listener)
    }

    private fun report(listener: Downloader.ProgressListener?, length: Long, bytes: Long) {
        val percent = if (length > 0) (100.0 * bytes / length).coerceIn(0.0, 100.0).toFloat()
            else C.PERCENTAGE_UNSET.toFloat()
        listener?.onProgress(length, bytes, percent)
    }

    override fun cancel() {
        cancelled = true
        probe?.cancel()
        writers.forEach(CacheWriter::cancel)
    }

    override fun remove() = savedAudio.removeDownload(request, cache)

    private fun checkCancellation() {
        if (cancelled || Thread.currentThread().isInterrupted) throw InterruptedIOException()
    }

    companion object {
        private const val MIN_PARALLEL_BYTES = 1_500_000L
    }
}

private class StrictRangeSource(
    private val http: HttpDataSource,
    private val total: Long,
) : DataSource by http {
    override fun open(dataSpec: DataSpec): Long {
        if (dataSpec.length <= 0) throw IOException("A bounded byte range is required.")
        val length = http.open(dataSpec)
        val end = dataSpec.position + dataSpec.length - 1
        val expected = "bytes ${dataSpec.position}-$end/$total"
        val actual = http.responseHeaders.entries.firstOrNull { it.key.equals("Content-Range", true) }
            ?.value?.singleOrNull()
        if (http.responseCode != 206 || actual != expected) {
            http.close()
            throw IOException("The server returned an unexpected byte range.")
        }
        return length
    }
}
