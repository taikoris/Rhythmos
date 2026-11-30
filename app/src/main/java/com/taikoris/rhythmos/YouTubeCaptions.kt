package com.taikoris.rhythmos

import java.util.Locale
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import org.json.JSONArray
import org.json.JSONObject

internal data class CaptionTrack(val url: HttpUrl, val languageCode: String, val automatic: Boolean)

internal data class YouTubeTranscript(
    val lines: List<LyricLine>,
    val languageCode: String,
    val automatic: Boolean,
) {
    val language: String get() = Locale.forLanguageTag(languageCode).displayName.ifBlank { languageCode }

    fun toJson() = JSONObject().put("language", languageCode).put("automatic", automatic)
        .put("lines", JSONArray().apply {
            lines.forEach { line ->
                put(JSONObject().put("position", line.position).put("text", line.text).put("end", line.endPosition))
            }
        })

    companion object {
        fun fromJson(json: JSONObject): YouTubeTranscript? {
            val language = json.getString("language")
            val lines = json.optJSONArray("lines").objects().mapNotNull { entry ->
                val position = entry.optLong("position", -1)
                val text = entry.optString("text").trim()
                if (position < 0 || text.isBlank()) null else
                    LyricLine(position, text, entry.optLong("end").takeIf { it > position })
            }.sortedBy(LyricLine::position).distinctBy(LyricLine::position).toList()
            return if (lines.isNotEmpty() && language.isNotBlank()) {
                YouTubeTranscript(lines, language, json.optBoolean("automatic"))
            } else null
        }
    }
}

internal fun captionTracks(player: JSONObject, videoId: String): List<CaptionTrack> =
    player.path("captions", "playerCaptionsTracklistRenderer")?.optJSONArray("captionTracks").objects()
        .mapNotNull { entry ->
            val url = entry.optString("baseUrl").toHttpUrlOrNull() ?: return@mapNotNull null
            if (!url.isHttps || url.host != "www.youtube.com" || url.port != 443 ||
                url.username.isNotEmpty() || url.password.isNotEmpty() ||
                url.encodedPath != "/api/timedtext" || url.queryParameter("v") != videoId
            ) return@mapNotNull null
            val language = entry.optString("languageCode").takeIf { Locale.forLanguageTag(it).language.isNotEmpty() }
                ?: return@mapNotNull null
            CaptionTrack(url, language, entry.optString("kind") == "asr")
        }.toList()

internal fun List<CaptionTrack>.preferredCaptions(locale: Locale): List<CaptionTrack> =
    sortedWith(compareBy<CaptionTrack> {
        val language = Locale.forLanguageTag(it.languageCode)
        when {
            language.language == locale.language -> 0
            language.language == "en" -> 1
            else -> 2
        }
    }.thenBy(CaptionTrack::automatic).thenBy { Locale.forLanguageTag(it.languageCode) != locale })

internal fun parseYouTubeCaptions(json: JSONObject): List<LyricLine> =
    json.optJSONArray("events").objects().mapNotNull { event ->
        val start = event.optLong("tStartMs", -1)
        val text = event.optJSONArray("segs").objects().joinToString("") { it.optString("utf8") }.trim()
        if (start < 0 || text.isBlank()) return@mapNotNull null
        val duration = event.optLong("dDurationMs")
        val end = duration.takeIf { it > 0 && it <= Long.MAX_VALUE - start }?.let { start + it }
        LyricLine(start, text, end)
    }.groupBy(LyricLine::position).toSortedMap().map { (start, cues) ->
        LyricLine(start, cues.map(LyricLine::text).distinct().joinToString("\n"), cues.mapNotNull(LyricLine::endPosition).maxOrNull())
    }
