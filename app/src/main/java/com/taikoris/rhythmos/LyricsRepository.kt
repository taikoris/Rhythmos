package com.taikoris.rhythmos

import android.content.Context
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.text.Normalizer
import java.util.Locale
import java.util.concurrent.TimeUnit
import kotlin.math.abs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject

internal data class LyricLine(val position: Long, val text: String)

internal sealed interface Lyrics {
    data class Synced(val lines: List<LyricLine>) : Lyrics
    data class Plain(val text: String) : Lyrics
    data object Instrumental : Lyrics
    data object Unavailable : Lyrics
}

internal class LyricsRepository(context: Context) {
    private val directory = File(context.cacheDir, "lyrics")
    private val http = OkHttpClient.Builder()
        .callTimeout(10, TimeUnit.SECONDS)
        .followSslRedirects(false)
        .build()

    suspend fun find(track: Track, durationMs: Long): Lyrics = withContext(Dispatchers.IO) {
        val artist = topicSuffix.replace(track.artist, "").trim()
        val unadornedTitle = videoLabel.replace(track.title, "").trim()
        val titleParts = artistSeparator.split(unadornedTitle, limit = 2)
        val title = if (titleParts.size == 2 && normalized(titleParts[0]) == normalized(artist)) {
            titleParts[1].trim()
        } else unadornedTitle
        if (title.isBlank() || artist.isBlank() || artist == "On this device") return@withContext Lyrics.Unavailable

        val expectedTitle = normalized(title)
        val expectedArtist = normalized(artist)
        val duration = durationMs.takeIf { it > 0 }?.div(1_000.0) ?: track.durationLabel?.durationSeconds()
        val key = listOf(track.id, expectedTitle, expectedArtist).joinToString("\n").toByteArray().sha256()
        val file = File(directory, "$key.json")

        fun match(entry: JSONObject): Match? {
            if (normalized(entry.optString("trackName")) != expectedTitle ||
                normalized(entry.optString("artistName")) != expectedArtist
            ) return null
            val actualDuration = entry.optDouble("duration")
            val difference = if (duration == null) 0.0 else abs(actualDuration - duration)
            if (!difference.isFinite() || difference > 5) return null
            val lyrics = entry.toLyrics() ?: return null
            return Match(entry, lyrics, difference)
        }

        val cached = runCatching { match(JSONObject(file.readText())) }.getOrNull()
        if (cached != null) return@withContext cached.lyrics

        val url = "https://lrclib.net/api/search".toHttpUrl().newBuilder()
            .addQueryParameter("track_name", title)
            .addQueryParameter("artist_name", artist)
            .build()
        val request = Request.Builder().url(url)
            .header("User-Agent", "Rhythmos (https://github.com/taikoris/Rhythmos)")
            .build()
        val entries = http.newCall(request).execute().use { response ->
            if (!response.isSuccessful) throw IOException("LRCLIB returned HTTP ${response.code}.")
            JSONArray(response.body?.string() ?: throw IOException("LRCLIB returned an empty response."))
        }
        val best = entries.objects().mapNotNull(::match).minWithOrNull(
            compareBy<Match> { it.difference }.thenBy { it.lyrics !is Lyrics.Synced },
        ) ?: return@withContext Lyrics.Unavailable
        ensureActive()
        cache(file, best.entry)
        best.lyrics
    }

    private fun cache(file: File, entry: JSONObject) {
        if (!directory.isDirectory && !directory.mkdirs()) return
        try {
            val staging = File.createTempFile("lyrics-", ".tmp", directory)
            try {
                staging.writeText(entry.toString())
                Files.move(staging.toPath(), file.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
            } finally {
                staging.delete()
            }
        } catch (_: IOException) {
            // The lyrics are still usable if storage is unavailable.
        }
    }

    private data class Match(val entry: JSONObject, val lyrics: Lyrics, val difference: Double)

    private companion object {
        val topicSuffix = Regex("""\s+-\s+Topic$""", RegexOption.IGNORE_CASE)
        val artistSeparator = Regex("""\s+[-–—]\s+""")
        val videoLabel = Regex(
            """\s*[\[(](?:official(?: music)? video|official audio|music video|lyrics? video|visualizer|audio)[\])]\s*$""",
            RegexOption.IGNORE_CASE,
        )
        val separators = Regex("""[^\p{L}\p{M}\p{N}]+""")

        fun normalized(text: String) = Normalizer.normalize(text, Normalizer.Form.NFKC)
            .lowercase(Locale.ROOT).replace("'", "").replace("’", "").replace(separators, " ").trim()
    }
}

private fun String.durationSeconds(): Double? {
    val parts = trim().split(':')
    if (parts.size !in 2..3) return null
    val seconds = parts.map { it.toIntOrNull()?.takeIf { part -> part >= 0 } ?: return null }
    if (seconds.drop(1).any { it >= 60 }) return null
    return seconds.fold(0.0) { total, part -> total * 60 + part }.takeIf { it > 0 }
}

private fun JSONObject.toLyrics(): Lyrics? {
    if (optBoolean("instrumental")) return Lyrics.Instrumental
    val synced = parseLrc(optString("syncedLyrics", ""))
    if (synced.isNotEmpty()) return Lyrics.Synced(synced)
    return optString("plainLyrics", "").trim().takeIf { it.isNotEmpty() && it != "null" }?.let { Lyrics.Plain(it) }
}

private val lrcTime = Regex("""\[(\d{1,3}):([0-5]\d)(?:[.:](\d{1,3}))?]""")
private val lrcOffset = Regex("""(?im)^\s*\[offset:([+-]?\d+)]\s*$""")

internal fun parseLrc(text: String): List<LyricLine> {
    val offset = lrcOffset.find(text)?.groupValues?.get(1)?.toIntOrNull()?.toLong() ?: 0L
    val lines = mutableListOf<LyricLine>()
    for (raw in text.lineSequence()) {
        val line = raw.trimStart()
        val times = mutableListOf<Long>()
        var end = 0
        while (end < line.length) {
            val stamp = lrcTime.matchAt(line, end) ?: break
            val (minutes, seconds, fraction) = stamp.destructured
            val milliseconds = fraction.padEnd(3, '0').toLong()
            times += ((minutes.toLong() * 60 + seconds.toLong()) * 1_000 + milliseconds - offset).coerceAtLeast(0)
            end = stamp.range.last + 1
        }
        val words = line.substring(end).trim()
        times.forEach { lines += LyricLine(it, words) }
    }
    if (lines.none { it.text.isNotEmpty() }) return emptyList()
    return lines.groupBy(LyricLine::position).toSortedMap().map { (position, entries) ->
        LyricLine(position, entries.map(LyricLine::text).filter(String::isNotEmpty).distinct().joinToString("\n"))
    }
}
