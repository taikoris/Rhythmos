@file:androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)

package com.taikoris.rhythmos

import android.content.ContentValues
import android.content.Context
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.media3.datasource.DataSourceInputStream
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.cache.Cache
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.datasource.cache.ContentMetadata
import androidx.media3.exoplayer.offline.DownloadRequest
import java.io.File
import java.io.IOException
import java.io.InputStream
import org.json.JSONObject

internal class SavedAudio(private val context: Context) {
    private val resolver = context.contentResolver
    private val files = context.getSharedPreferences("saved_audio", Context.MODE_PRIVATE)

    fun find(id: String): Uri? {
        val uri = files.getString(id, null)?.let(Uri::parse) ?: return null
        return runCatching {
            if (uri.scheme == "file") uri.takeIf { File(it.path.orEmpty()).length() > 0 }
            else resolver.query(uri, arrayOf(MediaStore.MediaColumns.IS_PENDING, MediaStore.MediaColumns.SIZE),
                null, null, null)?.use { cursor ->
                uri.takeIf { cursor.moveToFirst() && cursor.getInt(0) == 0 && cursor.getLong(1) > 0 }
            }
        }.getOrNull()
    }

    @Synchronized
    fun publishCached(request: DownloadRequest, cache: Cache, checkCancelled: () -> Unit = {}) {
        if (find(request.id) != null) return
        val key = request.customCacheKey ?: request.uri.toString()
        val length = cachedLength(request, cache)
        if (length <= 0) throw IOException("The audio download is incomplete.")
        val readOnly = CacheDataSource.Factory().setCache(cache).createDataSource()
        val spec = DataSpec.Builder().setUri(request.uri).setKey(key).setLength(length).build()
        DataSourceInputStream(readOnly, spec).use { input ->
            publish(request.id, request.data, input, length, checkCancelled)
        }
        cache.removeResource(key)
    }

    fun cachedLength(request: DownloadRequest, cache: Cache): Long {
        val key = request.customCacheKey ?: request.uri.toString()
        val length = ContentMetadata.getContentLength(cache.getContentMetadata(key))
        return if (length > 0 && cache.isCached(key, 0, length)) length else 0
    }

    private fun publish(id: String, data: ByteArray, input: InputStream, expectedBytes: Long, checkCancelled: () -> Unit) {
        val name = runCatching { JSONObject(data.decodeToString()).getString("title") }.getOrDefault(id)
            .replace(InvalidFilenameChars, " ").take(56).trim(' ', '.').ifBlank { id } + ".m4a"
        remove(id)
        if (Build.VERSION.SDK_INT >= 29) {
            val values = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, name)
                put(MediaStore.MediaColumns.MIME_TYPE, "audio/mp4")
                put(MediaStore.MediaColumns.RELATIVE_PATH, "${Environment.DIRECTORY_DOWNLOADS}/Rhythmos/")
                put(MediaStore.MediaColumns.IS_PENDING, 1)
            }
            val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                ?: throw IOException("Unable to create an audio file in Downloads.")
            try {
                remember(id, uri)
                val output = resolver.openOutputStream(uri) ?: throw IOException("Unable to open the audio file.")
                output.use { copyAudio(input, it, expectedBytes, checkCancelled) }
                val ready = ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }
                if (resolver.update(uri, ready, null, null) != 1) throw IOException("Unable to publish the audio file.")
            } catch (error: Exception) {
                runCatching { resolver.delete(uri, null, null) }
                files.edit().remove(id).apply()
                throw error
            }
        } else {
            publishLegacy(id, name, input, expectedBytes, checkCancelled)
        }
    }

    @Suppress("DEPRECATION")
    private fun publishLegacy(id: String, name: String, input: InputStream, bytes: Long, checkCancelled: () -> Unit) {
        val folder = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), "Rhythmos")
        if (!folder.isDirectory && !folder.mkdirs() && !folder.isDirectory) {
            throw IOException("Unable to create Downloads/Rhythmos.")
        }
        val temporary = File.createTempFile(".rhythmos-", ".part", folder)
        var destination: File? = null
        try {
            temporary.outputStream().use { copyAudio(input, it, bytes, checkCancelled) }
            var candidate = File(folder, name)
            var suffix = 2
            while (!candidate.createNewFile()) {
                candidate = File(folder, "${name.removeSuffix(".m4a")} (${suffix++}).m4a")
            }
            destination = candidate
            if (!temporary.renameTo(candidate)) throw IOException("Unable to save the audio file.")
            remember(id, Uri.fromFile(candidate))
            MediaScannerConnection.scanFile(context, arrayOf(candidate.path), arrayOf("audio/mp4"), null)
        } catch (error: Exception) {
            destination?.delete()
            files.edit().remove(id).apply()
            throw error
        } finally {
            temporary.delete()
        }
    }

    @Synchronized
    fun removeDownload(request: DownloadRequest, cache: Cache) {
        remove(request.id)
        cache.removeResource(request.customCacheKey ?: request.uri.toString())
    }

    private fun remove(id: String) {
        val uri = files.getString(id, null)?.let(Uri::parse) ?: return
        if (uri.scheme == "file") {
            val file = File(uri.path.orEmpty())
            if (file.exists() && !file.delete()) throw IOException("Unable to remove the saved audio file.")
        } else {
            resolver.delete(uri, null, null)
        }
        files.edit().remove(id).apply()
    }

    private fun remember(id: String, uri: Uri) {
        if (!files.edit().putString(id, uri.toString()).commit()) throw IOException("Unable to record the audio file.")
    }

    private fun copyAudio(input: InputStream, output: java.io.OutputStream, bytes: Long, checkCancelled: () -> Unit) {
        var remaining = bytes
        val buffer = ByteArray(64 * 1024)
        while (remaining > 0) {
            checkCancelled()
            val count = input.read(buffer, 0, minOf(remaining, buffer.size.toLong()).toInt())
            if (count < 0) throw IOException("The audio cache ended early.")
            output.write(buffer, 0, count)
            remaining -= count
        }
        checkCancelled()
    }

    private companion object {
        val InvalidFilenameChars = Regex("[\\\\/:*?\"<>|\\p{Cntrl}]")
    }
}
