package com.taikoris.rhythmos

import java.io.IOException
import java.util.concurrent.TimeUnit
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import org.json.JSONObject

internal class GitHubUpdateFeed(private val http: OkHttpClient) {
    fun latest(installed: String): AppRelease? {
        val request = Request.Builder().url(LATEST_RELEASE_API)
            .header("Accept", "application/vnd.github+json").build()
        execute(http, request).use { response ->
            if (response.code != 403 && response.code != 429) {
                return AppRelease.parseLatest(JSONObject(response.text()), installed)
            }
        }
        return latestFromWebsite(installed)
    }

    private fun latestFromWebsite(installed: String): AppRelease? {
        val redirectClient = http.newBuilder().followRedirects(false).build()
        val latestPage = Request.Builder().url("$RELEASES_URL/latest").head().build()
        val tag = execute(redirectClient, latestPage).use { response ->
            val location = response.header("Location")?.let(response.request.url::resolve)?.toString()
            val prefix = "$RELEASES_URL/tag/"
            if (!response.isRedirect || location?.startsWith(prefix) != true) {
                throw IOException("GitHub did not provide a stable release link.")
            }
            location.removePrefix(prefix)
        }
        if (!AppRelease.isNewer(tag, installed)) return null

        val assets = Request.Builder().url("$RELEASES_URL/expanded_assets/$tag")
            .header("Accept-Language", "en").build()
        val digest = execute(http, assets).use { response ->
            ASSET_DIGEST.find(response.text())?.groupValues?.get(1)
                ?: throw IOException("GitHub does not list a checksum for Rhythmos.apk.")
        }
        val apk = Request.Builder().url("$RELEASES_URL/download/$tag/Rhythmos.apk").head().build()
        val size = execute(http, apk).use { response ->
            if (!response.isSuccessful) throw IOException("GitHub returned HTTP ${response.code} for Rhythmos.apk.")
            response.header("Content-Length")?.toLongOrNull() ?: 0L
        }
        return AppRelease.fromPublishedArtifact(tag, size, digest)
    }

    private fun execute(client: OkHttpClient, request: Request): Response {
        val call = client.newCall(request)
        call.timeout().timeout(25, TimeUnit.SECONDS)
        return call.execute()
    }

    private fun Response.text(): String {
        if (!isSuccessful) throw IOException("GitHub returned HTTP $code.")
        return body?.string() ?: throw IOException("GitHub returned no release data.")
    }

    companion object {
        private const val LATEST_RELEASE_API = "https://api.github.com/repos/taikoris/Rhythmos/releases/latest"
        private val ASSET_DIGEST = Regex(
            "<clipboard-copy[^>]*aria-label=\"Copy to clipboard digest for Rhythmos\\.apk\"[^>]*value=\"sha256:([0-9a-f]{64})\"",
        )
    }
}
