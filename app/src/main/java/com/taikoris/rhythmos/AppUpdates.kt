package com.taikoris.rhythmos

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.MessageDigest
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONException
import org.json.JSONObject

internal data class AppUpdateState(
    val autoDownload: Boolean,
    val release: AppRelease?,
    val checked: Boolean,
    val ready: Boolean,
    val checking: Boolean = false,
    val downloading: Boolean = false,
    val progress: Float? = null,
    val problem: String? = null,
)

internal class AppUpdates(
    private val context: Context,
    private val http: OkHttpClient = OkHttpClient.Builder().followSslRedirects(false)
        .connectTimeout(12, TimeUnit.SECONDS).readTimeout(20, TimeUnit.SECONDS).build(),
) {
    private val preferences = context.getSharedPreferences("app_updates", Context.MODE_PRIVATE)
    private val feed = GitHubUpdateFeed(http)
    private val directory = File(context.cacheDir, "app-updates")
    private val verifier = UpdateApkVerifier(context.packageManager, context.packageName)
    private val notifications = context.getSystemService(NotificationManager::class.java)
    private val checkLock = Mutex()
    private val downloadLock = Mutex()
    val installedVersion = verifier.versionName
    private val initialRelease = readCache()
    private val mutableState = MutableStateFlow(AppUpdateState(
        autoDownload = preferences.getBoolean("auto_download", false),
        release = initialRelease,
        checked = preferences.getString("checked_version", null) == installedVersion,
        ready = initialRelease?.let(::hasApk) == true,
    ))
    val state = mutableState.asStateFlow()

    fun start() {
        val work = WorkManager.getInstance(context)
        work.enqueueUniquePeriodicWork(CHECK_PERIODIC, ExistingPeriodicWorkPolicy.KEEP,
            PeriodicWorkRequestBuilder<AppUpdateCheckWorker>(12, TimeUnit.HOURS)
                .setConstraints(network(NetworkType.CONNECTED)).build())
        if (!recentlyChecked()) {
            work.enqueueUniqueWork(CHECK_STARTUP, ExistingWorkPolicy.KEEP,
                OneTimeWorkRequestBuilder<AppUpdateCheckWorker>()
                    .setConstraints(network(NetworkType.CONNECTED)).build())
        }
        if (state.value.release == null) notifications.cancel(NOTIFICATION_ID)
    }

    suspend fun check(force: Boolean = false): Boolean = checkLock.withLock {
        if (!force && recentlyChecked()) {
            scheduleAutomaticDownload()
            return true
        }
        mutableState.update { it.copy(checking = true, problem = null) }
        try {
            val release = withContext(Dispatchers.IO) { feed.latest(installedVersion) }
            preferences.edit().putString("release", release?.toJson()?.toString())
                .putLong("last_check", System.currentTimeMillis()).putString("checked_version", installedVersion).apply()
            val ready = release?.let(::hasApk) == true
            mutableState.update { it.copy(release = release, checked = true, ready = ready) }
            if (release != null) notify(release, ready) else notifications.cancel(NOTIFICATION_ID)
            scheduleAutomaticDownload()
            true
        } catch (_: IOException) {
            mutableState.update { it.copy(problem = "Couldn't check for updates. Try again in a moment.") }
            false
        } catch (_: JSONException) {
            mutableState.update { it.copy(problem = "GitHub returned unreadable release details.") }
            false
        } finally {
            mutableState.update { it.copy(checking = false) }
        }
    }

    fun setAutoDownload(enabled: Boolean) {
        preferences.edit().putBoolean("auto_download", enabled).apply()
        mutableState.update { it.copy(autoDownload = enabled) }
        if (enabled) scheduleAutomaticDownload()
        else WorkManager.getInstance(context).cancelAllWorkByTag(AUTOMATIC_TAG)
    }

    fun downloadManually() {
        val current = state.value
        val release = current.release ?: return
        if (current.downloading || hasApk(release)) return
        mutableState.update { it.copy(problem = null) }
        scheduleDownload(release, automatic = false)
    }

    enum class DownloadResult { Success, Retry, Failure }

    suspend fun download(digest: String, automatic: Boolean, retrying: Boolean): DownloadResult = downloadLock.withLock {
        val release = state.value.release?.takeIf { it.sha256 == digest } ?: return DownloadResult.Success
        if (automatic && !state.value.autoDownload) return DownloadResult.Success
        mutableState.update { it.copy(downloading = true, problem = null, progress = null) }
        try {
            withContext(Dispatchers.IO) { if (!hasApk(release)) downloadAndVerify(release) }
            if (state.value.release?.sha256 == digest) {
                mutableState.update { it.copy(ready = true) }
                notify(release, ready = true)
            }
            DownloadResult.Success
        } catch (error: InvalidAppUpdate) {
            mutableState.update { it.copy(problem = error.message) }
            DownloadResult.Failure
        } catch (_: IOException) {
            mutableState.update { it.copy(problem = if (retrying) "Download interrupted. Retrying shortly."
                else "Couldn't download the update. Check your connection and available storage.") }
            if (retrying) DownloadResult.Retry else DownloadResult.Failure
        } finally {
            mutableState.update { it.copy(downloading = false, progress = null) }
        }
    }

    suspend fun verifiedApk(): File = downloadLock.withLock {
        val release = state.value.release ?: throw InvalidAppUpdate("Check for an update first.")
        val file = apk(release)
        try {
            withContext(Dispatchers.IO) {
                if (!hasApk(release) || file.inputStream().buffered().use { input ->
                    val digest = MessageDigest.getInstance("SHA-256")
                    val buffer = ByteArray(64 * 1024)
                    while (true) {
                        ensureActive()
                        val count = input.read(buffer)
                        if (count < 0) break
                        digest.update(buffer, 0, count)
                    }
                    digest.digest().hex()
                } != release.sha256) throw InvalidAppUpdate("The saved update is incomplete or changed. Download it again.")
                verifier.verifyPackage(file, release)
                file
            }
        } catch (error: IOException) {
            withContext(Dispatchers.IO) { file.delete() }
            mutableState.update { it.copy(ready = false, problem = error.message) }
            throw error
        }
    }

    private suspend fun downloadAndVerify(release: AppRelease) = withContext(Dispatchers.IO) {
        if (!directory.isDirectory && !directory.mkdirs()) throw IOException("Couldn't create the update cache.")
        directory.listFiles()?.filter { it.name.startsWith("pending-") }?.forEach { it.delete() }
        val staging = File.createTempFile("pending-", ".apk", directory)
        try {
            http.newCall(Request.Builder().url(release.downloadUrl).build()).execute().use { response ->
                if (!response.isSuccessful) throw IOException("The APK download returned HTTP ${response.code}.")
                val body = response.body ?: throw IOException("The APK download is empty.")
                val digest = MessageDigest.getInstance("SHA-256")
                var received = 0L
                var displayedPercent = -1
                body.byteStream().use { input ->
                    staging.outputStream().buffered().use { output ->
                        val buffer = ByteArray(64 * 1024)
                        while (true) {
                            ensureActive()
                            val count = input.read(buffer)
                            if (count < 0) break
                            received += count
                            if (received > release.size) throw InvalidAppUpdate("The downloaded APK is larger than expected.")
                            digest.update(buffer, 0, count)
                            output.write(buffer, 0, count)
                            val percent = (100.0 * received / release.size).toInt()
                            if (percent != displayedPercent) {
                                displayedPercent = percent
                                mutableState.update { it.copy(progress = percent / 100f) }
                            }
                        }
                    }
                }
                if (received != release.size) throw IOException("The APK download ended early.")
                if (digest.digest().hex() != release.sha256) throw InvalidAppUpdate("The APK checksum does not match GitHub.")
                verifier.verifyPackage(staging, release)
            }
            ensureActive()
            Files.move(staging.toPath(), apk(release).toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
        } finally {
            staging.delete()
        }
    }

    private fun scheduleAutomaticDownload() {
        val current = state.value
        val release = current.release ?: return
        if (current.autoDownload && !hasApk(release)) scheduleDownload(release, automatic = true)
    }

    private fun scheduleDownload(release: AppRelease, automatic: Boolean) {
        val constraints = network(if (automatic) NetworkType.UNMETERED else NetworkType.CONNECTED)
        val worker = OneTimeWorkRequestBuilder<AppUpdateDownloadWorker>().setConstraints(constraints)
            .setInputData(workDataOf("digest" to release.sha256, "automatic" to automatic))
        if (automatic) worker.addTag(AUTOMATIC_TAG)
        WorkManager.getInstance(context).enqueueUniqueWork("app-update-${release.sha256}",
            if (automatic) ExistingWorkPolicy.KEEP else ExistingWorkPolicy.REPLACE, worker.build())
    }

    private fun notify(release: AppRelease, ready: Boolean) {
        if (Build.VERSION.SDK_INT >= 33 &&
            context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) return
        val key = "${release.sha256}:$ready"
        if (preferences.getString("notification", null) == key || !notifications.areNotificationsEnabled()) return
        notifications.createNotificationChannel(NotificationChannel(CHANNEL, "App updates", NotificationManager.IMPORTANCE_DEFAULT))
        val open = PendingIntent.getActivity(context, NOTIFICATION_ID,
            Intent(context, MainActivity::class.java).putExtra(OPEN_UPDATES, true),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val notification = Notification.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_download).setContentTitle("Rhythmos ${release.tag}")
            .setContentText(if (ready) "Update ready to install" else "A new app update is available")
            .setContentIntent(open).setAutoCancel(true)
        if (ready) {
            val install = PendingIntent.getActivity(context, NOTIFICATION_ID,
                Intent(context, UpdateInstallerActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
            notification.addAction(Notification.Action.Builder(null, "Install update", install).build())
        }
        try {
            notifications.notify(NOTIFICATION_ID, notification.build())
            preferences.edit().putString("notification", key).apply()
        } catch (_: SecurityException) {
            // Notification permission may change while the app is checking for updates.
        }
    }

    private fun readCache(): AppRelease? = runCatching {
        preferences.getString("release", null)?.let { AppRelease.fromCache(JSONObject(it), installedVersion) }
    }.getOrNull()

    private fun recentlyChecked(): Boolean = preferences.getString("checked_version", null) == installedVersion &&
        System.currentTimeMillis() - preferences.getLong("last_check", 0) in 0 until CHECK_AGE_MS

    private fun apk(release: AppRelease) = File(directory, "Rhythmos-${release.sha256}.apk")
    private fun hasApk(release: AppRelease) = apk(release).let { it.isFile && it.length() == release.size }
    private fun network(type: NetworkType) = Constraints.Builder().setRequiredNetworkType(type).build()

    companion object {
        const val OPEN_UPDATES = "open_app_updates"
        private const val CHECK_PERIODIC = "app-updates-periodic"
        private const val CHECK_STARTUP = "app-updates-startup"
        private const val CHECK_AGE_MS = 6 * 60 * 60 * 1_000L
        private const val AUTOMATIC_TAG = "app-update-automatic"
        private const val CHANNEL = "app_updates"
        private const val NOTIFICATION_ID = 20
    }
}

class AppUpdateCheckWorker(context: Context, parameters: WorkerParameters) : CoroutineWorker(context, parameters) {
    override suspend fun doWork(): Result {
        val success = (applicationContext as RhythmosApp).updates.check()
        return if (success) Result.success() else if (runAttemptCount < 2) Result.retry() else Result.failure()
    }
}

class AppUpdateDownloadWorker(context: Context, parameters: WorkerParameters) : CoroutineWorker(context, parameters) {
    override suspend fun doWork(): Result {
        val digest = inputData.getString("digest") ?: return Result.failure()
        val updates = (applicationContext as RhythmosApp).updates
        return when (updates.download(digest, inputData.getBoolean("automatic", false), retrying = runAttemptCount < 2)) {
            AppUpdates.DownloadResult.Success -> Result.success()
            AppUpdates.DownloadResult.Retry -> Result.retry()
            AppUpdates.DownloadResult.Failure -> Result.failure()
        }
    }
}
