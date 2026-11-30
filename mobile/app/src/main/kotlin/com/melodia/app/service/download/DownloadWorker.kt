package com.melodia.app.service.download

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.melodia.app.data.local.downloads.DownloadedSongRecord
import com.melodia.app.data.local.downloads.LocalDownloadStore
import com.melodia.app.data.local.security.AesCipherManager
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

        private val httpClient = OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(60, TimeUnit.SECONDS)
            .build()
    }

    override suspend fun doWork(): Result {
        val songId = inputData.getString(KEY_SONG_ID) ?: return Result.failure()
        val title = inputData.getString(KEY_TITLE) ?: "Unknown Title"
        val artist = inputData.getString(KEY_ARTIST) ?: "Unknown Artist"
        val audioUrl = inputData.getString(KEY_AUDIO_URL) ?: return Result.failure()
        if (!audioUrl.startsWith("http")) return Result.failure()

        val store = LocalDownloadStore.getInstance(File(applicationContext.filesDir, "melodia_downloads"))
        val targetFile = File(store.downloadsDir(), "$songId.enc")
        val tempFile = File(store.downloadsDir(), "$songId.enc.part")

        return try {
            val request = Request.Builder().url(audioUrl).build()
            httpClient.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    tempFile.delete()
                    return if (response.code >= 500) Result.retry() else Result.failure()
                }

                val body = response.body ?: return Result.failure()
                val totalBytes = body.contentLength().coerceAtLeast(0L)
                var downloadedBytes = 0L
                val startedAtMs = System.currentTimeMillis()

                body.byteStream().use { input ->
                    FileOutputStream(tempFile).use { rawOut ->
                        AesCipherManager.getEncryptStream(rawOut).use { cipherOut ->
                            val buffer = ByteArray(16 * 1024)
                            var lastProgressReport = 0L
                            while (true) {
                                if (isStopped) {
                                    tempFile.delete()
                                    return Result.retry()
                                }
                                val read = input.read(buffer)
                                if (read == -1) break
                                cipherOut.write(buffer, 0, read)
                                downloadedBytes += read

                                if (downloadedBytes - lastProgressReport >= 128 * 1024 || downloadedBytes == totalBytes) {
                                    lastProgressReport = downloadedBytes
                                    val elapsedSec = ((System.currentTimeMillis() - startedAtMs) / 1000.0).coerceAtLeast(0.1)
                                    val speedBps = (downloadedBytes / elapsedSec).toLong().coerceAtLeast(0L)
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
                            }
                            cipherOut.flush()
                        }
                    }
                }

                if (targetFile.exists()) targetFile.delete()
                if (!tempFile.renameTo(targetFile)) {
                    tempFile.copyTo(targetFile, overwrite = true)
                    tempFile.delete()
                }

                store.saveRecord(
                    DownloadedSongRecord(
                        songId = songId,
                        title = title,
                        artist = artist,
                        artistId = inputData.getString(KEY_ARTIST_ID).orEmpty(),
                        album = inputData.getString(KEY_ALBUM).orEmpty(),
                        albumId = inputData.getString(KEY_ALBUM_ID).orEmpty(),
                        durationSec = inputData.getInt(KEY_DURATION_SEC, 0),
                        audioUrl = audioUrl,
                        coverUrl = inputData.getString(KEY_COVER_URL).orEmpty(),
                        isLossless = inputData.getBoolean(KEY_IS_LOSSLESS, true),
                        bitrateKbps = inputData.getInt(KEY_BITRATE_KBPS, 320),
                        lyrics = inputData.getString(KEY_LYRICS),
                        playCount = inputData.getLong(KEY_PLAY_COUNT, 0L),
                        encryptedFilePath = targetFile.absolutePath,
                        sizeBytes = targetFile.length(),
                        downloadedAtEpochMs = System.currentTimeMillis()
                    )
                )
            }
            Result.success()
        } catch (_: IOException) {
            tempFile.delete()
            Result.retry()
        } catch (_: Exception) {
            tempFile.delete()
            Result.failure()
        }
    }
}
