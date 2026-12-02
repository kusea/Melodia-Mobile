package com.melodia.app.service.download

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.melodia.app.MainActivity
import com.melodia.app.R
import com.melodia.app.data.local.downloads.DownloadGuardPolicy
import com.melodia.app.data.local.downloads.DownloadedSongRecord
import com.melodia.app.data.local.downloads.LocalDownloadStore
import com.melodia.app.data.local.downloads.PausedDownloadRecord
import com.melodia.app.data.local.preferences.AppLocaleManager
import com.melodia.app.data.local.security.AesCipherManager
import com.melodia.app.data.remote.firebase.FirebaseProvider
import kotlinx.coroutines.CancellationException
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.util.concurrent.TimeUnit

class DownloadWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    companion object {
        const val KEY_USER_ID = "userId"
        const val KEY_SONG_ID = "songId"
        const val KEY_TITLE = "title"
        const val KEY_ARTIST = "artist"
        const val KEY_ARTIST_ID = "artistId"
        const val KEY_ALBUM = "album"
        const val KEY_ALBUM_ID = "albumId"
        const val KEY_DURATION_SEC = "durationSec"
        const val KEY_AUDIO_URL = "audioUrl"
        const val KEY_COVER_URL = "coverUrl"
        const val KEY_IS_LOSSLESS = "isLossless"
        const val KEY_BITRATE_KBPS = "bitrateKbps"
        const val KEY_LYRICS = "lyrics"
        const val KEY_PLAY_COUNT = "playCount"

        const val KEY_PROGRESS_BYTES = "downloadedBytes"
        const val KEY_TOTAL_BYTES = "totalBytes"
        const val KEY_SPEED_BPS = "speedBytesPerSec"

        const val DOWNLOAD_CHANNEL_ID = "melodia_downloads"
        private const val NOTIFICATION_THROTTLE_BYTES = 256L * 1024L
        private const val WORK_PROGRESS_THROTTLE_BYTES = 128L * 1024L

        private val httpClient = OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(60, TimeUnit.SECONDS)
            .build()
    }

    override suspend fun doWork(): Result {
        val songId = inputData.getString(KEY_SONG_ID) ?: return Result.failure()
        val title = inputData.getString(KEY_TITLE) ?: "Unknown Title"
        val artist = inputData.getString(KEY_ARTIST) ?: "Unknown Artist"
        val coverUrl = inputData.getString(KEY_COVER_URL).orEmpty()
        val audioUrl = inputData.getString(KEY_AUDIO_URL) ?: return Result.failure()
        if (!audioUrl.startsWith("http")) return Result.failure()

        val userId = inputData.getString(KEY_USER_ID)?.takeIf { it.isNotBlank() }
            ?: runCatching {
                FirebaseProvider.auth.currentUser?.takeIf { !it.isAnonymous }?.uid
            }.getOrNull()
            ?: return Result.failure()

        val store = LocalDownloadStore.getInstance(
            baseDir = File(applicationContext.filesDir, "melodia_downloads"),
            userScoped = true
        )
        val downloadsDir = store.downloadsDirForUser(userId) ?: return Result.failure()
        val startGen = store.currentGeneration(userId)
        val rawPartFile = store.rawPartFile(songId, userId)
        val encryptTempFile = File(downloadsDir, "$songId.enc.tmp")
        val targetFile = File(downloadsDir, "$songId.enc")

        val existingBytes = if (rawPartFile.exists()) rawPartFile.length() else 0L
        var lastKnownTotalBytes = existingBytes

        return try {
            val requestBuilder = Request.Builder().url(audioUrl)
            if (existingBytes > 0L) {
                requestBuilder.addHeader("Range", "bytes=$existingBytes-")
            }

            var stoppedDuringDownload = false
            httpClient.newCall(requestBuilder.build()).execute().use { response ->
                if (response.code == 416) {
                    rawPartFile.delete()
                    store.removePausedTask(songId, userId)
                    cancelNotification(songId)
                    return Result.retry()
                }
                if (!response.isSuccessful) {
                    if (response.code >= 500) {
                        cancelNotification(songId)
                        return Result.retry()
                    }
                    rawPartFile.delete()
                    store.removePausedTask(songId, userId)
                    showFinalNotification(songId, "Download failed", title, isError = true)
                    return Result.failure()
                }

                val body = response.body ?: run {
                    showFinalNotification(songId, "Download failed", title, isError = true)
                    return Result.failure()
                }

                val isAppend = DownloadGuardPolicy.shouldAppendRangeResponse(response.code, existingBytes)
                val contentRangeTotal = parseContentRangeTotal(response.header("Content-Range"))
                val contentLength = body.contentLength().coerceAtLeast(0L)
                val totalBytes = when {
                    contentRangeTotal > 0L -> contentRangeTotal
                    isAppend && contentLength > 0L -> existingBytes + contentLength
                    else -> contentLength
                }
                lastKnownTotalBytes = totalBytes

                var downloadedBytes = if (isAppend) existingBytes else 0L
                val startedAtMs = System.currentTimeMillis()
                val sessionStartBytes = downloadedBytes

                showProgressNotification(songId, title, downloadedBytes, totalBytes)

                body.byteStream().use { input ->
                    FileOutputStream(rawPartFile, isAppend).use { rawOut ->
                        val buffer = ByteArray(16 * 1024)
                        var lastWorkProgressReport = downloadedBytes
                        var lastNotifyReport = downloadedBytes

                        while (true) {
                            if (isStopped) {
                                rawOut.flush()
                                stoppedDuringDownload = true
                                break
                            }
                            val read = input.read(buffer)
                            if (read == -1) break
                            rawOut.write(buffer, 0, read)
                            downloadedBytes += read

                            val shouldReportWork =
                                downloadedBytes - lastWorkProgressReport >= WORK_PROGRESS_THROTTLE_BYTES ||
                                    (totalBytes > 0L && downloadedBytes >= totalBytes)
                            if (shouldReportWork) {
                                lastWorkProgressReport = downloadedBytes
                                val elapsedSec = ((System.currentTimeMillis() - startedAtMs) / 1000.0).coerceAtLeast(0.1)
                                val sessionBytes = (downloadedBytes - sessionStartBytes).coerceAtLeast(0L)
                                val speedBps = (sessionBytes / elapsedSec).toLong().coerceAtLeast(0L)
                                setProgress(
                                    workDataOf(
                                        KEY_SONG_ID to songId,
                                        KEY_TITLE to title,
                                        KEY_ARTIST to artist,
                                        KEY_PROGRESS_BYTES to downloadedBytes,
                                        KEY_TOTAL_BYTES to totalBytes.coerceAtLeast(downloadedBytes),
                                        KEY_SPEED_BPS to speedBps
                                    )
                                )
                            }

                            if (downloadedBytes - lastNotifyReport >= NOTIFICATION_THROTTLE_BYTES ||
                                (totalBytes > 0L && downloadedBytes >= totalBytes)
                            ) {
                                lastNotifyReport = downloadedBytes
                                showProgressNotification(songId, title, downloadedBytes, totalBytes)
                            }
                        }
                        rawOut.flush()
                    }
                }

                if (stoppedDuringDownload) {
                    return handleStopped(store, userId, startGen, songId, title, artist, coverUrl, rawPartFile, lastKnownTotalBytes)
                }
            }

            if (store.isDeleted(songId, userId) || store.currentGeneration(userId) != startGen) {
                rawPartFile.delete()
                encryptTempFile.delete()
                cancelNotification(songId)
                return Result.failure()
            }

            if (encryptTempFile.exists()) encryptTempFile.delete()
            rawPartFile.inputStream().use { rawIn ->
                FileOutputStream(encryptTempFile).use { encOut ->
                    AesCipherManager.getEncryptStream(encOut).use { cipherOut ->
                        rawIn.copyTo(cipherOut, bufferSize = 16 * 1024)
                        cipherOut.flush()
                    }
                }
            }

            if (targetFile.exists()) targetFile.delete()
            if (!encryptTempFile.renameTo(targetFile)) {
                encryptTempFile.copyTo(targetFile, overwrite = true)
                encryptTempFile.delete()
            }
            rawPartFile.delete()

            val record = DownloadedSongRecord(
                songId = songId,
                title = title,
                artist = artist,
                artistId = inputData.getString(KEY_ARTIST_ID).orEmpty(),
                album = inputData.getString(KEY_ALBUM).orEmpty(),
                albumId = inputData.getString(KEY_ALBUM_ID).orEmpty(),
                durationSec = inputData.getInt(KEY_DURATION_SEC, 0),
                audioUrl = audioUrl,
                coverUrl = coverUrl,
                isLossless = inputData.getBoolean(KEY_IS_LOSSLESS, true),
                bitrateKbps = inputData.getInt(KEY_BITRATE_KBPS, 320),
                lyrics = inputData.getString(KEY_LYRICS),
                playCount = inputData.getLong(KEY_PLAY_COUNT, 0L),
                encryptedFilePath = targetFile.absolutePath,
                sizeBytes = targetFile.length(),
                downloadedAtEpochMs = System.currentTimeMillis()
            )
            if (!store.saveRecordIfActive(record, startGen, userId)) {
                targetFile.delete()
                encryptTempFile.delete()
                rawPartFile.delete()
                cancelNotification(songId)
                return Result.failure()
            }
            val localizedCtx = AppLocaleManager.wrapContext(applicationContext)
            showFinalNotification(
                songId,
                localizedCtx.getString(R.string.download_notif_complete_title),
                "$title • $artist",
                isError = false
            )
            Result.success()
        } catch (ce: CancellationException) {
            encryptTempFile.delete()
            handleStopped(store, userId, startGen, songId, title, artist, coverUrl, rawPartFile, lastKnownTotalBytes)
            throw ce
        } catch (_: IOException) {
            encryptTempFile.delete()
            if (isStopped) {
                return handleStopped(store, userId, startGen, songId, title, artist, coverUrl, rawPartFile, lastKnownTotalBytes)
            }
            cancelNotification(songId)
            Result.retry()
        } catch (_: Exception) {
            encryptTempFile.delete()
            rawPartFile.delete()
            store.removePausedTask(songId, userId)
            val localizedCtx = AppLocaleManager.wrapContext(applicationContext)
            showFinalNotification(
                songId,
                localizedCtx.getString(R.string.download_notif_failed_title),
                title,
                isError = true
            )
            Result.failure()
        }
    }

    private fun handleStopped(
        store: LocalDownloadStore,
        userId: String,
        startGen: Long,
        songId: String,
        title: String,
        artist: String,
        coverUrl: String,
        rawPartFile: File,
        totalBytes: Long
    ): Result {
        cancelNotification(songId)
        if (store.isDeleted(songId, userId) || store.currentGeneration(userId) != startGen) {
            rawPartFile.delete()
            return Result.failure()
        }
        val persistedBytes = if (rawPartFile.exists()) rawPartFile.length() else 0L
        store.savePausedTask(
            PausedDownloadRecord(
                songId = songId,
                title = title,
                artist = artist,
                coverUrl = coverUrl,
                rawPartPath = rawPartFile.absolutePath,
                downloadedBytes = persistedBytes,
                totalBytes = totalBytes.coerceAtLeast(persistedBytes)
            ),
            userId = userId
        )
        return Result.retry()
    }

    private fun parseContentRangeTotal(contentRange: String?): Long {
        if (contentRange.isNullOrBlank()) return 0L
        val slashIndex = contentRange.lastIndexOf('/')
        if (slashIndex < 0 || slashIndex == contentRange.lastIndex) return 0L
        return contentRange.substring(slashIndex + 1).trim().toLongOrNull()?.coerceAtLeast(0L) ?: 0L
    }

    private fun notificationIdFor(songId: String): Int =
        (songId.hashCode() and 0x3FFFFFFF) + 2000

    private fun canPostNotifications(): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            return ContextCompat.checkSelfPermission(
                applicationContext,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
        }
        return true
    }

    private fun getNotificationManager(): NotificationManager? {
        val manager = applicationContext.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
            ?: return null
        val localizedCtx = AppLocaleManager.wrapContext(applicationContext)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val existing = manager.getNotificationChannel(DOWNLOAD_CHANNEL_ID)
            if (existing == null) {
                val channel = NotificationChannel(
                    DOWNLOAD_CHANNEL_ID,
                    localizedCtx.getString(R.string.download_notif_channel_name),
                    NotificationManager.IMPORTANCE_LOW
                )
                manager.createNotificationChannel(channel)
            }
        }
        return manager
    }

    private fun contentPendingIntent(): PendingIntent {
        val intent = Intent(applicationContext, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        return PendingIntent.getActivity(
            applicationContext,
            0,
            intent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
    }

    private fun showProgressNotification(
        songId: String,
        title: String,
        downloadedBytes: Long,
        totalBytes: Long
    ) {
        if (!canPostNotifications()) return
        val manager = getNotificationManager() ?: return
        val localizedCtx = AppLocaleManager.wrapContext(applicationContext)
        val indeterminate = totalBytes <= 0L
        val progressPercent = if (!indeterminate) {
            ((downloadedBytes * 100L) / totalBytes).toInt().coerceIn(0, 100)
        } else {
            0
        }
        val notification = NotificationCompat.Builder(applicationContext, DOWNLOAD_CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle(localizedCtx.getString(R.string.download_notif_downloading_title, title))
            .setContentText(
                if (indeterminate) {
                    localizedCtx.getString(R.string.download_notif_downloading_text)
                } else {
                    "$progressPercent%"
                }
            )
            .setProgress(100, progressPercent, indeterminate)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(contentPendingIntent())
            .build()
        manager.notify(notificationIdFor(songId), notification)
    }

    private fun showFinalNotification(
        songId: String,
        header: String,
        body: String,
        isError: Boolean
    ) {
        if (!canPostNotifications()) return
        val manager = getNotificationManager() ?: return
        val icon = if (isError) {
            android.R.drawable.stat_notify_error
        } else {
            android.R.drawable.stat_sys_download_done
        }
        val notification = NotificationCompat.Builder(applicationContext, DOWNLOAD_CHANNEL_ID)
            .setSmallIcon(icon)
            .setContentTitle(header)
            .setContentText(body)
            .setProgress(0, 0, false)
            .setOngoing(false)
            .setAutoCancel(true)
            .setContentIntent(contentPendingIntent())
            .build()
        manager.notify(notificationIdFor(songId), notification)
    }

    private fun cancelNotification(songId: String) {
        val manager = applicationContext.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
            ?: return
        manager.cancel(notificationIdFor(songId))
    }
}
