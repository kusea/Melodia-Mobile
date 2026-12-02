package com.melodia.app.data.repository

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.StatFs
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.workDataOf
import com.melodia.app.data.local.downloads.DownloadGuardPolicy
import com.melodia.app.data.local.downloads.LocalDownloadStore
import com.melodia.app.data.local.downloads.Mp3DeviceExporter
import com.melodia.app.data.local.downloads.PausedDownloadRecord
import com.melodia.app.data.local.preferences.SettingsDataStore
import com.melodia.app.domain.model.DownloadStatus
import com.melodia.app.domain.model.DownloadTask
import com.melodia.app.domain.model.Song
import com.melodia.app.domain.repository.AuthRepository
import com.melodia.app.domain.repository.CatalogRepository
import com.melodia.app.domain.repository.DownloadEnqueueOutcome
import com.melodia.app.domain.repository.DownloadRepository
import com.melodia.app.domain.repository.Mp3ExportResult
import com.melodia.app.domain.repository.StorageInfo
import com.melodia.app.service.download.DownloadWorker
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.flow.map
import java.io.File
import java.util.concurrent.TimeUnit

class DownloadRepositoryImpl(
    private val context: Context,
    private val localDownloadStore: LocalDownloadStore,
    private val settingsDataStore: SettingsDataStore,
    private val authRepository: AuthRepository,
    private val catalogRepository: CatalogRepository,
    private val isOnlineProvider: () -> Boolean = { true },
    private val mp3DeviceExporter: Mp3DeviceExporter = Mp3DeviceExporter(
        context = context,
        localDownloadStore = localDownloadStore,
        isOnlineProvider = isOnlineProvider
    )
) : DownloadRepository {

    companion object {
        const val DOWNLOAD_TAG = "melodia_download"
    }

    private val workManager = WorkManager.getInstance(context.applicationContext)
    private val pendingMetadata = MutableStateFlow<Map<String, Song>>(emptyMap())

    override fun getDownloadedSongs(): Flow<List<Song>> =
        localDownloadStore.recordsFlow.map { records ->
            records.sortedByDescending { it.downloadedAtEpochMs }.map { it.toSong() }
        }

    override fun getActiveTasks(): Flow<List<DownloadTask>> =
        combine(
            workManager.getWorkInfosByTagFlow(DOWNLOAD_TAG),
            pendingMetadata,
            localDownloadStore.pausedRecordsFlow
        ) { workInfos, metadataMap, pausedRecords ->
            val workTasks = workInfos.mapNotNull { info ->
                if (info.state == WorkInfo.State.SUCCEEDED || info.state == WorkInfo.State.CANCELLED) {
                    return@mapNotNull null
                }
                val songIdTag = info.tags.firstOrNull { it.startsWith("song:") }?.removePrefix("song:")
                val songId = info.progress.getString(DownloadWorker.KEY_SONG_ID) ?: songIdTag ?: return@mapNotNull null
                val meta = metadataMap[songId]
                val title = info.progress.getString(DownloadWorker.KEY_TITLE) ?: meta?.title ?: songId
                val artist = info.progress.getString(DownloadWorker.KEY_ARTIST) ?: meta?.artist ?: ""
                val downloaded = info.progress.getLong(DownloadWorker.KEY_PROGRESS_BYTES, 0L)
                val total = info.progress.getLong(DownloadWorker.KEY_TOTAL_BYTES, 0L)
                val speedBps = info.progress.getLong(DownloadWorker.KEY_SPEED_BPS, 0L)
                val status = when (info.state) {
                    WorkInfo.State.ENQUEUED, WorkInfo.State.BLOCKED -> DownloadStatus.QUEUED
                    WorkInfo.State.RUNNING -> DownloadStatus.DOWNLOADING
                    WorkInfo.State.FAILED -> DownloadStatus.FAILED
                    else -> DownloadStatus.PAUSED
                }
                DownloadTask(
                    songId = songId,
                    title = title,
                    artist = artist,
                    coverUrl = meta?.coverUrl.orEmpty(),
                    totalBytes = total.coerceAtLeast(1L),
                    downloadedBytes = downloaded,
                    speedBytesPerSec = speedBps,
                    status = status
                )
            }
            val activeIds = workTasks.mapTo(mutableSetOf()) { it.songId }
            val pausedTasks = pausedRecords
                .filterNot { it.songId in activeIds }
                .map { paused ->
                    DownloadTask(
                        songId = paused.songId,
                        title = paused.title,
                        artist = paused.artist,
                        coverUrl = paused.coverUrl,
                        totalBytes = paused.totalBytes.coerceAtLeast(1L),
                        downloadedBytes = paused.downloadedBytes,
                        speedBytesPerSec = 0L,
                        status = DownloadStatus.PAUSED
                    )
                }
            workTasks + pausedTasks
        }

    override suspend fun enqueueDownload(song: Song, allowCellularOnce: Boolean): DownloadEnqueueOutcome {
        val user = authRepository.getCurrentUser().firstOrNull()
        val activeUid = user?.takeIf { !it.isGuest }?.id
        if (activeUid != null) {
            localDownloadStore.setActiveUser(activeUid)
            localDownloadStore.clearDeletedMark(song.id, activeUid)
        }
        val alreadyDownloaded = localDownloadStore.getLocalFilePath(song.id) != null
        val freeBytes = readFreeBytes()
        val wifiOnly = settingsDataStore.isWifiOnly.first()
        val isUnmetered = isOnUnmeteredNetwork()

        val outcome = DownloadGuardPolicy.determineEnqueueOutcome(
            isAuthenticated = user != null,
            isGuest = user?.isGuest == true,
            alreadyDownloaded = alreadyDownloaded,
            freeBytes = freeBytes,
            isWifiOnly = wifiOnly,
            isOnUnmeteredNetwork = isUnmetered,
            allowCellularOnce = allowCellularOnce
        )

        if (outcome != DownloadEnqueueOutcome.QUEUED && outcome != DownloadEnqueueOutcome.WAITING_FOR_WIFI) {
            return outcome
        }

        val ownerUid = activeUid ?: return DownloadEnqueueOutcome.GUEST_BLOCKED
        localDownloadStore.removePausedTask(song.id, ownerUid)
        pendingMetadata.value = pendingMetadata.value + (song.id to song)

        val constraints = Constraints.Builder()
            .setRequiredNetworkType(DownloadGuardPolicy.requiredNetworkType(wifiOnly, allowCellularOnce))
            .build()

        val inputData = workDataOf(
            DownloadWorker.KEY_USER_ID to ownerUid,
            DownloadWorker.KEY_SONG_ID to song.id,
            DownloadWorker.KEY_TITLE to song.title,
            DownloadWorker.KEY_ARTIST to song.artist,
            DownloadWorker.KEY_ARTIST_ID to song.artistId,
            DownloadWorker.KEY_ALBUM to song.album,
            DownloadWorker.KEY_ALBUM_ID to song.albumId,
            DownloadWorker.KEY_DURATION_SEC to song.durationSec,
            DownloadWorker.KEY_AUDIO_URL to song.audioUrl,
            DownloadWorker.KEY_COVER_URL to song.coverUrl,
            DownloadWorker.KEY_IS_LOSSLESS to song.isLossless,
            DownloadWorker.KEY_BITRATE_KBPS to song.bitrateKbps,
            DownloadWorker.KEY_LYRICS to song.lyrics,
            DownloadWorker.KEY_PLAY_COUNT to song.playCount
        )

        val request = OneTimeWorkRequestBuilder<DownloadWorker>()
            .setConstraints(constraints)
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 10, TimeUnit.SECONDS)
            .addTag(DOWNLOAD_TAG)
            .addTag("song:${song.id}")
            .setInputData(inputData)
            .build()

        workManager.enqueueUniqueWork(
            "download_${song.id}",
            ExistingWorkPolicy.REPLACE,
            request
        )
        return outcome
    }

    override suspend fun pauseDownload(songId: String) {
        val activeUid = authRepository.getCurrentUser().firstOrNull()?.takeIf { !it.isGuest }?.id
            ?: localDownloadStore.currentActiveUserId()
            ?: return
        val existingWork = runCatching {
            workManager.getWorkInfosForUniqueWorkFlow("download_$songId").firstOrNull()
        }.getOrNull()?.firstOrNull()
        val meta = pendingMetadata.value[songId]
        val rawPartFile = localDownloadStore.rawPartFile(songId, activeUid)
        val existingPaused = localDownloadStore.getPausedTasks().find { it.songId == songId }

        val progressBytes = existingWork?.progress?.getLong(DownloadWorker.KEY_PROGRESS_BYTES, 0L) ?: 0L
        val partBytes = if (rawPartFile.exists()) rawPartFile.length() else 0L
        val downloadedBytes = maxOf(progressBytes, partBytes, existingPaused?.downloadedBytes ?: 0L)
        val totalBytes = maxOf(
            existingWork?.progress?.getLong(DownloadWorker.KEY_TOTAL_BYTES, 0L) ?: 0L,
            existingPaused?.totalBytes ?: 0L,
            downloadedBytes
        )
        val title = existingWork?.progress?.getString(DownloadWorker.KEY_TITLE)
            ?: meta?.title
            ?: existingPaused?.title
            ?: songId
        val artist = existingWork?.progress?.getString(DownloadWorker.KEY_ARTIST)
            ?: meta?.artist
            ?: existingPaused?.artist
            ?: ""
        val coverUrl = meta?.coverUrl ?: existingPaused?.coverUrl.orEmpty()

        localDownloadStore.savePausedTask(
            PausedDownloadRecord(
                songId = songId,
                title = title,
                artist = artist,
                coverUrl = coverUrl,
                rawPartPath = rawPartFile.absolutePath,
                downloadedBytes = downloadedBytes,
                totalBytes = totalBytes
            ),
            userId = activeUid
        )
        workManager.cancelUniqueWork("download_$songId")
    }

    override suspend fun resumeDownload(songId: String): DownloadEnqueueOutcome? {
        val song = pendingMetadata.value[songId]
            ?: catalogRepository.getSongById(songId).firstOrNull()
            ?: return null
        return enqueueDownload(song, allowCellularOnce = false)
    }

    override suspend fun deleteDownload(songId: String) {
        localDownloadStore.markDeleted(songId)
        workManager.cancelUniqueWork("download_$songId")
        pendingMetadata.value = pendingMetadata.value - songId
        localDownloadStore.deleteRecord(songId)
    }

    override suspend fun clearTransientDownloadsOnLogout() {
        workManager.cancelAllWorkByTag(DOWNLOAD_TAG)
        runCatching { workManager.pruneWork() }
        pendingMetadata.value = emptyMap()
        localDownloadStore.clearTransientForUser()
        localDownloadStore.setActiveUser(null)
    }

    override suspend fun clearAllDownloads() {
        workManager.cancelAllWorkByTag(DOWNLOAD_TAG)
        runCatching { workManager.pruneWork() }
        pendingMetadata.value = emptyMap()
        localDownloadStore.clearAll()
    }

    override suspend fun exportMp3ToDevice(song: Song): Result<Mp3ExportResult> {
        val user = authRepository.getCurrentUser().firstOrNull()
        if (user == null || user.isGuest) {
            return Result.failure(IllegalStateException("Sign in required"))
        }
        localDownloadStore.setActiveUser(user.id)
        return withContext(Dispatchers.IO) {
            runCatching { mp3DeviceExporter.export(song) }
        }
    }

    override fun getStorageInfo(): Flow<StorageInfo> =
        combine(
            localDownloadStore.recordsFlow,
            settingsDataStore.isWifiOnly
        ) { records, wifiOnly ->
            val melodiaUsed = records.sumOf { it.sizeBytes }
            val stat = runCatching { StatFs(context.filesDir.absolutePath) }.getOrNull()
            val total = stat?.totalBytes ?: 0L
            val free = stat?.availableBytes ?: 0L
            val otherUsed = (total - free - melodiaUsed).coerceAtLeast(0L)
            StorageInfo(
                melodiaUsedBytes = melodiaUsed,
                otherUsedBytes = otherUsed,
                freeBytes = free,
                isWifiOnly = wifiOnly
            )
        }

    private fun isOnUnmeteredNetwork(): Boolean = runCatching {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            ?: return false
        val network = cm.activeNetwork ?: return false
        val caps = cm.getNetworkCapabilities(network) ?: return false
        caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED)
    }.getOrDefault(false)

    private fun readFreeBytes(): Long = runCatching {
        StatFs(File(context.filesDir.absolutePath).absolutePath).availableBytes
    }.getOrDefault(0L)
}
