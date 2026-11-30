package com.taikoris.rhythmos

import android.content.Context
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.provider.OpenableColumns
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

internal data class Playlist(val id: String, val name: String, val tracks: List<Track>, val sourceId: String? = null)

internal class MusicLibrary(private val context: Context) {
    private val resolver = context.contentResolver
    private val preferences = context.getSharedPreferences("library", Context.MODE_PRIVATE)

    fun read(collection: String): List<Track> = readArray(collection).toTracks()

    fun save(collection: String, tracks: List<Track>) {
        preferences.edit().putString(collection, tracks.toJson().toString()).apply()
    }

    fun readPlaylists(): List<Playlist> = readArray("playlists").readObjects { json ->
        Playlist(json.getString("id"), json.getString("name"),
            json.getJSONArray("tracks").toTracks().distinctBy(Track::id), json.optString("sourceId").ifBlank { null })
    }

    fun savePlaylists(playlists: List<Playlist>) {
        val json = JSONArray()
        for (playlist in playlists) {
            json.put(JSONObject()
                .put("id", playlist.id)
                .put("name", playlist.name)
                .put("sourceId", playlist.sourceId)
                .put("tracks", playlist.tracks.toJson()))
        }
        preferences.edit().putString("playlists", json.toString()).apply()
    }

    private fun readArray(key: String) =
        runCatching { JSONArray(preferences.getString(key, "[]")) }.getOrElse { JSONArray() }

    private fun JSONArray.toTracks() = readObjects(Track::fromJson)

    private fun List<Track>.toJson() = JSONArray().also { array ->
        forEach { array.put(it.toJson()) }
    }

    private fun <T> JSONArray.readObjects(decode: (JSONObject) -> T): List<T> =
        (0 until length()).mapNotNull { index ->
            optJSONObject(index)?.let { runCatching { decode(it) }.getOrNull() }
        }

    fun readLocalFile(uri: Uri): Track {
        val name = resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
            ?.use { if (it.moveToFirst()) it.getString(0) else null }
            ?.substringBeforeLast('.')?.takeIf { it.isNotBlank() } ?: "Audio file"
        val track = Track("file_${UUID.randomUUID()}", name, "On this device", localUri = uri.toString())
        val reader = MediaMetadataRetriever()
        return try {
            reader.setDataSource(context, uri)
            track.copy(
                title = reader.extractMetadata(MediaMetadataRetriever.METADATA_KEY_TITLE)
                    ?.takeIf { it.isNotBlank() } ?: name,
                artist = reader.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ARTIST)
                    ?.takeIf { it.isNotBlank() } ?: track.artist,
            )
        } catch (error: RuntimeException) {
            track
        } finally {
            reader.release()
        }
    }
}
