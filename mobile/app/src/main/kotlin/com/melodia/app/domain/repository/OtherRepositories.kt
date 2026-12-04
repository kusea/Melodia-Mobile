package com.melodia.app.domain.repository

import com.melodia.app.domain.model.DownloadTask
import com.melodia.app.domain.model.SleepTimerConfig
import com.melodia.app.domain.model.Song
import com.melodia.app.domain.model.User
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.serialization.Serializable

@Serializable
enum class RepeatMode {
    OFF,
    ALL,
    ONE
}

enum class DownloadEnqueueOutcome {
    QUEUED,
    WAITING_FOR_WIFI,
    INSUFFICIENT_STORAGE,
    ALREADY_DOWNLOADED,
    GUEST_BLOCKED
}

interface AuthRepository {
    val isSessionRestoring: StateFlow<Boolean>
        get() = MutableStateFlow(false)
    fun getCurrentUser(): Flow<User?>
    suspend fun login(email: String, password: String): Result<User>
    suspend fun register(username: String, email: String, password: String): Result<User>
    suspend fun loginAsGuest(): User
    suspend fun logout()
    suspend fun savePreferredGenres(genres: List<String>)
    suspend fun requestArtistRole(artistName: String): Result<Unit> = Result.failure(UnsupportedOperationException())
    suspend fun deleteAccount(password: String): Result<Unit> = Result.failure(UnsupportedOperationException())
}

interface DownloadRepository {
    fun getDownloadedSongs(): Flow<List<Song>>
    fun getActiveTasks(): Flow<List<DownloadTask>>
    suspend fun enqueueDownload(song: Song, allowCellularOnce: Boolean = false): DownloadEnqueueOutcome
    suspend fun pauseDownload(songId: String)
    suspend fun resumeDownload(songId: String): DownloadEnqueueOutcome?
    suspend fun deleteDownload(songId: String)
    suspend fun clearTransientDownloadsOnLogout() {}
    suspend fun clearAllDownloads() {}
    suspend fun exportMp3ToDevice(song: Song): Result<Mp3ExportResult> =
        Result.failure(UnsupportedOperationException())
    fun getStorageInfo(): Flow<StorageInfo>
}

data class Mp3ExportResult(
    val fileName: String,
    val relativeFolder: String
)

data class StorageInfo(
    val melodiaUsedBytes: Long,
    val otherUsedBytes: Long,
    val freeBytes: Long,
    val isWifiOnly: Boolean = true
)

interface PlayerRepository {
    val currentSong: StateFlow<Song?>
    val isPlaying: StateFlow<Boolean>
    val currentPositionMs: StateFlow<Long>
    val durationMs: StateFlow<Long>
    val isShuffleEnabled: StateFlow<Boolean>
    val repeatMode: StateFlow<RepeatMode>
    val isBuffering: StateFlow<Boolean>
    val currentQueue: StateFlow<List<Song>>
    val sleepTimerConfig: StateFlow<SleepTimerConfig>
    val guestPreviewReached: StateFlow<Boolean>
    val playbackError: StateFlow<String?>

    fun playSong(song: Song, queue: List<Song> = listOf(song))
    fun playNext(song: Song)
    fun addToQueue(song: Song)
    fun dismissGuestPreviewNotice()
    fun dismissPlaybackError()
    fun togglePlayPause()
    fun seekTo(positionMs: Long)
    fun skipToNext()
    fun skipToPrevious()
    fun toggleShuffle()
    fun toggleRepeat()
    fun reorderQueue(fromIndex: Int, toIndex: Int)
    fun removeFromQueue(index: Int)
    fun clearQueue()
    fun setSleepTimer(minutes: Int, smoothFadeOut: Boolean)
    fun cancelSleepTimer()
}
