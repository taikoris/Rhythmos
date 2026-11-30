package com.taikoris.rhythmos

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioFormat
import android.media.AudioPlaybackCaptureConfiguration
import android.media.AudioRecord
import android.media.MediaRecorder
import android.media.projection.MediaProjection
import android.os.Build
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.AtomicFile
import android.util.Base64
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.io.File
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.KeyStore
import java.util.Locale
import java.util.UUID
import java.util.concurrent.TimeUnit
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import kotlin.math.abs
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.Callback
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

internal data class SongMatch(
    val title: String, val artist: String, val album: String, val link: String?,
    val seenAt: Long = System.currentTimeMillis(), val starred: Boolean = false,
) {
    val id get() = "$artist\n$title".lowercase(Locale.ROOT)
    fun toJson() = JSONObject().put("title", title).put("artist", artist).put("album", album)
        .put("link", link).put("seenAt", seenAt).put("starred", starred)

    companion object {
        fun fromJson(json: JSONObject): SongMatch? {
            val title = json.optString("title").trim()
            val artist = json.optString("artist").trim()
            if (title.isEmpty() || artist.isEmpty()) return null
            val url = songLink(json.optString("link").ifBlank { json.optString("song_link") })
            return SongMatch(title, artist, json.optString("album").trim(), url,
                json.optLong("seenAt", System.currentTimeMillis()), json.optBoolean("starred"))
        }

        fun songLink(value: String): String? = value.toHttpUrlOrNull()
            ?.takeIf { it.isHttps && it.host in linkHosts }
            ?.toString()

        private val linkHosts = setOf("song.link", "audd.io", "odesli.co", "www.shazam.com", "shazam.com")
    }
}

internal enum class RecognitionProvider { Shazam, AudD }

internal class RecognitionProblem(message: String) : Exception(message)

internal class SongRecognitionClient(
    private val http: OkHttpClient = OkHttpClient.Builder().followRedirects(false)
        .callTimeout(20, TimeUnit.SECONDS).build(),
) {
    suspend fun identify(sample: ByteArray, provider: RecognitionProvider, token: String?) = when (provider) {
        RecognitionProvider.Shazam -> shazam(sample)
        RecognitionProvider.AudD -> audd(sample, requireNotNull(token))
    }

    private suspend fun shazam(sample: ByteArray): SongMatch? {
        val signature = withContext(Dispatchers.Default) { shazamFingerprint(sample) } ?: return null
        val body = JSONObject()
            .put("timezone", "UTC")
            .put("timestamp", System.currentTimeMillis())
            .put("signature", JSONObject().put("uri", signature.uri).put("samplems", signature.durationMs))
            .put("context", JSONObject())
            .put("geolocation", JSONObject())
        val id = UUID.randomUUID()
        val requestId = UUID.randomUUID()
        val request = Request.Builder()
            .url("https://amp.shazam.com/discovery/v5/en/US/android/-/tag/$id/$requestId?sync=true&shazamapiversion=v3")
            .header("User-Agent", "Rhythmos/2.2 (Android)")
            .header("Accept", "application/json")
            .post(body.toString().toRequestBody("application/json".toMediaType()))
            .build()
        return execute(request, ::parseShazam)
    }

    private suspend fun audd(sample: ByteArray, token: String): SongMatch? {
        val body = MultipartBody.Builder().setType(MultipartBody.FORM)
            .addFormDataPart("api_token", token)
            .addFormDataPart("file", "clip.wav", sample.toRequestBody("audio/wav".toMediaType()))
            .build()
        val request = Request.Builder().url("https://api.audd.io/").post(body).build()
        return execute(request, ::parseAudD)
    }

    private suspend fun execute(request: Request, parse: (Response) -> SongMatch?): SongMatch? {
        return suspendCancellableCoroutine { continuation ->
            val call = http.newCall(request)
            continuation.invokeOnCancellation { call.cancel() }
            call.enqueue(object : Callback {
                override fun onFailure(call: Call, e: IOException) {
                    continuation.resumeWith(Result.failure(e))
                }

                override fun onResponse(call: Call, response: Response) {
                    continuation.resumeWith(runCatching { response.use(parse) })
                }
            })
        }
    }

    private fun parseShazam(response: Response): SongMatch? {
        if (response.code in 400..499 && response.code !in setOf(408, 429)) {
            throw RecognitionProblem("Shazam is unavailable. Try again later or choose AudD.")
        }
        val json = readJson(response)
        val matches = json.optJSONArray("matches") ?: throw IOException("Shazam returned an unreadable response.")
        if (matches.length() == 0) return null
        val track = json.optJSONObject("track") ?: throw IOException("Shazam returned no track details.")
        val title = track.optString("title").trim()
        val artist = track.optString("subtitle").trim()
        if (title.isEmpty() || artist.isEmpty()) throw IOException("Shazam returned incomplete track details.")
        val album = track.optJSONArray("sections").objects().firstOrNull { it.optString("type") == "SONG" }
            ?.optJSONArray("metadata").objects().firstOrNull { it.optString("title").equals("album", ignoreCase = true) }
            ?.optString("text").orEmpty().trim()
        val link = SongMatch.songLink(track.optString("url"))
            ?: SongMatch.songLink(track.optJSONObject("share")?.optString("href").orEmpty())
        return SongMatch(title, artist, album, link)
    }

    private fun parseAudD(response: Response): SongMatch? {
        if (response.code in 400..499 && response.code != 408) {
            throw RecognitionProblem("AudD rejected the request. Check your token and usage limit.")
        }
        val json = readJson(response)
        if (json.optString("status") != "success") {
            throw RecognitionProblem("AudD couldn't match the clip. Check your token and usage limit.")
        }
        return json.optJSONObject("result")?.let(SongMatch::fromJson)
    }

    private fun readJson(response: Response): JSONObject {
        if (!response.isSuccessful) throw IOException("Recognition service is unavailable.")
        val source = response.body?.source() ?: throw IOException("Recognition returned an empty response.")
        if (source.request(256 * 1024L + 1)) throw IOException("Recognition response was too large.")
        return try {
            JSONObject(source.readUtf8())
        } catch (_: JSONException) {
            throw IOException("Recognition service returned an unreadable response.")
        }
    }
}

private class RecognitionStore(context: Context) {
    private val preferences = context.getSharedPreferences("recognition", Context.MODE_PRIVATE)
    private val pending = AtomicFile(File(context.filesDir, "recognition-pending.wav"))
    val hasPending get() = pending.baseFile.isFile

    fun readProvider(): RecognitionProvider = RecognitionProvider.entries.firstOrNull {
        it.name == preferences.getString("provider", null)
    } ?: RecognitionProvider.Shazam

    fun saveProvider(provider: RecognitionProvider) {
        preferences.edit().putString("provider", provider.name).apply()
    }

    fun readHistory(): List<SongMatch> = runCatching {
        JSONArray(preferences.getString("history", "[]")).objects().mapNotNull(SongMatch::fromJson).toList()
    }.getOrDefault(emptyList())

    fun saveHistory(history: List<SongMatch>) {
        preferences.edit().putString("history", JSONArray(history.map(SongMatch::toJson)).toString()).apply()
    }

    fun readToken(): String? {
        val encrypted = preferences.getString("token", null) ?: return null
        return runCatching {
            val parts = encrypted.split(':', limit = 2).map { Base64.decode(it, Base64.NO_WRAP) }
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, secret(), GCMParameterSpec(128, parts[0]))
            cipher.doFinal(parts[1]).decodeToString()
        }.getOrNull()
    }

    fun saveToken(token: String) {
        if (token.isBlank()) {
            preferences.edit().remove("token").apply()
            return
        }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, secret())
        val value = listOf(cipher.iv, cipher.doFinal(token.encodeToByteArray()))
            .joinToString(":") { Base64.encodeToString(it, Base64.NO_WRAP) }
        preferences.edit().putString("token", value).apply()
    }

    private fun secret(): SecretKey {
        val alias = "rhythmos-recognition"
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (store.getKey(alias, null) as? SecretKey)?.let { return it }
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").apply {
            init(KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .build())
        }.generateKey()
    }

    fun savePending(bytes: ByteArray) {
        val output = pending.startWrite()
        try {
            output.write(bytes)
            pending.finishWrite(output)
        } catch (error: IOException) {
            pending.failWrite(output)
            throw error
        }
    }

    fun readPending(): ByteArray = pending.readFully()
    fun removePending() = pending.delete()
}

internal class SongRecognition(private val context: Context) {
    private val store = RecognitionStore(context)
    private val service = SongRecognitionClient()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var capture: Job? = null
    private var foregroundService = false
    private var token by mutableStateOf(store.readToken())
    var provider by mutableStateOf(store.readProvider())
        private set
    val configured get() = provider == RecognitionProvider.Shazam || token != null
    var pending by mutableStateOf(store.hasPending)
        private set
    var history by mutableStateOf(store.readHistory())
        private set
    var phase by mutableStateOf<String?>(null)
        private set
    var status by mutableStateOf<String?>(null)
        private set

    fun selectProvider(value: RecognitionProvider) {
        if (phase != null || provider == value) return
        store.saveProvider(value)
        provider = value
        status = null
    }

    fun saveToken(value: String) {
        if (phase != null) return
        val key = value.trim()
        try {
            store.saveToken(key)
            token = key.ifBlank { null }
            status = if (token != null) "Token saved. Tap Listen to identify a song." else "AudD token removed."
        } catch (_: Exception) {
            status = "Couldn't store the token. Try again."
        }
    }

    fun listen() { start() }
    fun retryPending() { start(retry = true) }
    fun listenInService(automatic: Boolean, projection: MediaProjection?) =
        start(automatic = automatic, projection = projection, inService = true)

    private fun start(
        automatic: Boolean = false, retry: Boolean = false,
        projection: MediaProjection? = null, inService: Boolean = false,
    ): Job? {
        if (!configured || phase != null) return null
        val selected = provider
        val key = token
        foregroundService = inService
        status = null
        return scope.launch {
            try {
                do {
                    phase = when {
                        retry -> "Matching song…"
                        projection != null -> "Listening to device audio…"
                        else -> "Listening…"
                    }
                    val bytes = withContext(Dispatchers.IO) {
                        if (retry) store.readPending() else recordSample(context, projection)
                    }
                    if (bytes == null) {
                        if (!automatic) throw RecognitionProblem(
                            if (projection == null) "No audio detected. Move closer to the music and try again."
                            else "No device audio detected. Play music in an app that allows audio capture.",
                        )
                        phase = "Listening again shortly…"
                        delay(12_000)
                        continue
                    }
                    phase = "Matching song…"
                    val result = try {
                        service.identify(bytes, selected, key)
                    } catch (_: IOException) {
                        if (!retry) {
                            withContext(Dispatchers.IO) { store.savePending(bytes) }
                            pending = true
                        }
                        status = "Clip saved for later. Retry when ${selected.name} is reachable."
                        break
                    }
                    if (retry) discardPending()
                    val previous = result?.let { match -> history.firstOrNull { it.id == match.id } }
                    if (result != null) {
                        val entry = result.copy(starred = previous?.starred == true)
                        updateHistory(listOf(entry) + history.filterNot { it.id == entry.id })
                        status = "Found ${entry.title}"
                    } else status = "No match. Try again closer to the music."
                    if (automatic) {
                        phase = "Listening again shortly…"
                        delay(12_000)
                    }
                } while (automatic)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (problem: RecognitionProblem) {
                status = problem.message
            } catch (_: Exception) {
                status = "Couldn't identify the clip. Check microphone access and try again."
            } finally {
                foregroundService = false
                phase = null
            }
        }.also { capture = it }
    }

    fun stop() { capture?.cancel() }
    fun stopLocal() { if (!foregroundService) stop() }
    fun showError(message: String) { status = message }
    fun discardPending() { store.removePending(); pending = false }
    fun toggleStar(id: String) = updateHistory(history.map { if (it.id == id) it.copy(starred = !it.starred) else it })
    fun remove(id: String) = updateHistory(history.filterNot { it.id == id })

    private fun updateHistory(matches: List<SongMatch>) {
        history = matches.filterIndexed { index, match -> index < 120 || match.starred }
        store.saveHistory(history)
    }
}

@SuppressLint("MissingPermission")
private suspend fun recordSample(context: Context, projection: MediaProjection?): ByteArray? {
    if (context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
        throw RecognitionProblem("Allow microphone access to identify music.")
    }
    val rate = RECOGNITION_SAMPLE_RATE
    val samples = rate * 10
    val size = samples * 2
    val minimum = AudioRecord.getMinBufferSize(rate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
    if (minimum <= 0) throw RecognitionProblem("This microphone format is unavailable.")
    val builder = AudioRecord.Builder()
        .setAudioFormat(AudioFormat.Builder().setSampleRate(rate).setChannelMask(AudioFormat.CHANNEL_IN_MONO)
            .setEncoding(AudioFormat.ENCODING_PCM_16BIT).build())
        .setBufferSizeInBytes(maxOf(minimum, 4096))
    if (projection != null && Build.VERSION.SDK_INT >= 29) {
        builder.setAudioPlaybackCaptureConfig(AudioPlaybackCaptureConfiguration.Builder(projection)
            .addMatchingUsage(android.media.AudioAttributes.USAGE_MEDIA)
            .addMatchingUsage(android.media.AudioAttributes.USAGE_GAME).build())
    } else {
        builder.setAudioSource(MediaRecorder.AudioSource.MIC)
    }
    val audio = builder.build()
    val bytes = ByteArray(RECOGNITION_WAV_HEADER_SIZE + size)
    val wave = ByteBuffer.wrap(bytes, RECOGNITION_WAV_HEADER_SIZE, size)
        .order(ByteOrder.LITTLE_ENDIAN).asShortBuffer()
    val buffer = ShortArray(1024)
    var audible = false
    try {
        if (audio.state != AudioRecord.STATE_INITIALIZED) throw RecognitionProblem("Microphone is unavailable.")
        audio.startRecording()
        var read = 0
        while (read < samples) {
            currentCoroutineContext().ensureActive()
            val count = audio.read(buffer, 0, minOf(buffer.size, samples - read), AudioRecord.READ_BLOCKING)
            if (count <= 0) throw RecognitionProblem("Audio capture stopped before the sample was ready.")
            wave.put(buffer, 0, count)
            if (!audible) audible = (0 until count).any { abs(buffer[it].toInt()) > 120 }
            read += count
        }
    } finally {
        try {
            if (audio.recordingState == AudioRecord.RECORDSTATE_RECORDING) audio.stop()
        } finally {
            audio.release()
        }
    }
    if (!audible) return null
    ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        .put("RIFF".encodeToByteArray()).putInt(36 + size).put("WAVEfmt ".encodeToByteArray())
        .putInt(16).putShort(1).putShort(1).putInt(rate).putInt(rate * 2)
        .putShort(2).putShort(16).put("data".encodeToByteArray()).putInt(size)
    return bytes
}
