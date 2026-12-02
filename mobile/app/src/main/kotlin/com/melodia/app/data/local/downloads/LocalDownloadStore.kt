package com.melodia.app.data.local.downloads

import androidx.work.NetworkType
import com.melodia.app.domain.model.Song
import com.melodia.app.domain.repository.DownloadEnqueueOutcome
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File

object DownloadGuardPolicy {
    const val MIN_FREE_BYTES: Long = 200L * 1024L * 1024L

    fun hasSufficientStorage(freeBytes: Long): Boolean = freeBytes >= MIN_FREE_BYTES

    fun requiredNetworkType(isWifiOnly: Boolean, allowCellularOnce: Boolean = false): NetworkType =
        if (isWifiOnly && !allowCellularOnce) NetworkType.UNMETERED else NetworkType.CONNECTED

    fun canUserDownload(isAuthenticated: Boolean, isGuest: Boolean): Boolean =
        isAuthenticated && !isGuest

    fun determineEnqueueOutcome(
        isAuthenticated: Boolean,
        isGuest: Boolean,
        alreadyDownloaded: Boolean,
        freeBytes: Long,
        isWifiOnly: Boolean,
        isOnUnmeteredNetwork: Boolean,
        allowCellularOnce: Boolean = false
    ): DownloadEnqueueOutcome {
        if (!canUserDownload(isAuthenticated, isGuest)) return DownloadEnqueueOutcome.GUEST_BLOCKED
        if (alreadyDownloaded) return DownloadEnqueueOutcome.ALREADY_DOWNLOADED
        if (!hasSufficientStorage(freeBytes)) return DownloadEnqueueOutcome.INSUFFICIENT_STORAGE
        if (isWifiOnly && !isOnUnmeteredNetwork && !allowCellularOnce) return DownloadEnqueueOutcome.WAITING_FOR_WIFI
        return DownloadEnqueueOutcome.QUEUED
    }

    fun shouldAppendRangeResponse(httpStatusCode: Int, existingBytes: Long): Boolean =
        httpStatusCode == 206 && existingBytes > 0L
}

@Serializable
data class PausedDownloadRecord(
    val songId: String,
    val title: String,
    val artist: String,
    val coverUrl: String = "",
    val rawPartPath: String,
    val downloadedBytes: Long = 0L,
    val totalBytes: Long = 0L
)

@Serializable
data class DownloadedSongRecord(
    val songId: String,
    val title: String,
    val artist: String,
    val artistId: String,
    val album: String,
    val albumId: String,
    val durationSec: Int,
    val audioUrl: String,
    val coverUrl: String,
    val isLossless: Boolean,
    val bitrateKbps: Int,
    val lyrics: String? = null,
    val playCount: Long = 0L,
    val encryptedFilePath: String,
    val sizeBytes: Long,
    val downloadedAtEpochMs: Long
) {
    fun toSong(): Song = Song(
        id = songId,
        title = title,
        artist = artist,
        artistId = artistId,
        album = album,
        albumId = albumId,
        durationSec = durationSec,
        audioUrl = audioUrl,
        coverUrl = coverUrl,
        isLossless = isLossless,
        bitrateKbps = bitrateKbps,
        isDownloaded = true,
        isFavorite = false,
        lyrics = lyrics,
        playCount = playCount
    )
}

class LocalDownloadStore(private val baseDir: File) {

    companion object {
        private val instances = mutableMapOf<String, LocalDownloadStore>()

        fun getInstance(baseDir: File): LocalDownloadStore {
            val key = runCatching { baseDir.canonicalPath }.getOrDefault(baseDir.absolutePath)
            return synchronized(instances) {
                instances.getOrPut(key) { LocalDownloadStore(baseDir) }
            }
        }
    }

    private val json = Json { ignoreUnknownKeys = true; prettyPrint = false }
    private val indexFile: File
        get() = File(baseDir, "downloads_index.json")
    private val pausedFile: File
        get() = File(baseDir, "downloads_paused.json")

    private val lock = Any()
    private val _recordsFlow = MutableStateFlow<List<DownloadedSongRecord>>(emptyList())
    val recordsFlow: StateFlow<List<DownloadedSongRecord>> = _recordsFlow.asStateFlow()

    private val _pausedRecordsFlow = MutableStateFlow<List<PausedDownloadRecord>>(emptyList())
    val pausedRecordsFlow: StateFlow<List<PausedDownloadRecord>> = _pausedRecordsFlow.asStateFlow()

    private val deletedSongIds = mutableSetOf<String>()
    private var clearGeneration: Long = 0L

    init {
        baseDir.mkdirs()
        _recordsFlow.value = readJsonList(indexFile)
        _pausedRecordsFlow.value = readJsonList(pausedFile)
    }

    fun downloadsDir(): File = File(baseDir, "files").apply { mkdirs() }

    fun rawPartFile(songId: String): File = File(downloadsDir(), "$songId.raw.part")

    fun currentGeneration(): Long = synchronized(lock) { clearGeneration }

    fun markDeleted(songId: String) {
        synchronized(lock) { deletedSongIds.add(songId) }
    }

    fun clearDeletedMark(songId: String) {
        synchronized(lock) { deletedSongIds.remove(songId) }
    }

    fun isDeleted(songId: String): Boolean = synchronized(lock) { songId in deletedSongIds }

    fun getAllRecords(): List<DownloadedSongRecord> = _recordsFlow.value

    fun getPausedTasks(): List<PausedDownloadRecord> = _pausedRecordsFlow.value

    fun getLocalFilePath(songId: String): String? {
        val rec = _recordsFlow.value.find { it.songId == songId } ?: return null
        val file = File(rec.encryptedFilePath)
        return if (file.exists()) file.absolutePath else null
    }

    fun totalMelodiaBytes(): Long = _recordsFlow.value.sumOf { it.sizeBytes }

    fun saveRecord(record: DownloadedSongRecord) {
        synchronized(lock) {
            val updated = _recordsFlow.value.filterNot { it.songId == record.songId } + record
            writeAtomicJson(indexFile, "downloads_index.json.tmp", json.encodeToString(updated))
            _recordsFlow.value = updated
        }
    }

    /**
     * Atomically verifies that [record] was neither deleted nor invalidated by a logout/clear
     * ([expectedGeneration]) before persisting it and clearing any matching paused task.
     */
    fun saveRecordIfActive(record: DownloadedSongRecord, expectedGeneration: Long): Boolean {
        synchronized(lock) {
            if (record.songId in deletedSongIds || clearGeneration != expectedGeneration) {
                return false
            }
            val updatedRecords = _recordsFlow.value.filterNot { it.songId == record.songId } + record
            writeAtomicJson(indexFile, "downloads_index.json.tmp", json.encodeToString(updatedRecords))
            _recordsFlow.value = updatedRecords

            val updatedPaused = _pausedRecordsFlow.value.filterNot { it.songId == record.songId }
            if (updatedPaused.size != _pausedRecordsFlow.value.size) {
                writeAtomicJson(pausedFile, "downloads_paused.json.tmp", json.encodeToString(updatedPaused))
                _pausedRecordsFlow.value = updatedPaused
            }
            return true
        }
    }

    fun savePausedTask(record: PausedDownloadRecord) {
        synchronized(lock) {
            val updated = _pausedRecordsFlow.value.filterNot { it.songId == record.songId } + record
            writeAtomicJson(pausedFile, "downloads_paused.json.tmp", json.encodeToString(updated))
            _pausedRecordsFlow.value = updated
        }
    }

    /**
     * Removes paused task metadata without deleting the `.raw.part` partial file.
     */
    fun removePausedTask(songId: String) {
        synchronized(lock) {
            val updated = _pausedRecordsFlow.value.filterNot { it.songId == songId }
            if (updated.size != _pausedRecordsFlow.value.size) {
                writeAtomicJson(pausedFile, "downloads_paused.json.tmp", json.encodeToString(updated))
                _pausedRecordsFlow.value = updated
            }
        }
    }

    fun deleteRecord(songId: String) {
        synchronized(lock) {
            deletedSongIds.add(songId)
            val target = _recordsFlow.value.find { it.songId == songId }
            if (target != null) {
                runCatching { File(target.encryptedFilePath).delete() }
            }
            val pausedTarget = _pausedRecordsFlow.value.find { it.songId == songId }
            if (pausedTarget != null) {
                runCatching { File(pausedTarget.rawPartPath).delete() }
            }
            runCatching {
                File(downloadsDir(), "$songId.enc").delete()
                File(downloadsDir(), "$songId.enc.tmp").delete()
                File(downloadsDir(), "$songId.enc.part").delete()
                rawPartFile(songId).delete()
            }

            val updatedRecords = _recordsFlow.value.filterNot { it.songId == songId }
            writeAtomicJson(indexFile, "downloads_index.json.tmp", json.encodeToString(updatedRecords))
            _recordsFlow.value = updatedRecords

            val updatedPaused = _pausedRecordsFlow.value.filterNot { it.songId == songId }
            writeAtomicJson(pausedFile, "downloads_paused.json.tmp", json.encodeToString(updatedPaused))
            _pausedRecordsFlow.value = updatedPaused
        }
    }

    /**
     * Deletes all downloaded encrypted files, partial files, paused records, and indexes on logout.
     */
    fun clearAll() {
        synchronized(lock) {
            clearGeneration++
            deletedSongIds.clear()
            runCatching {
                downloadsDir().listFiles()?.forEach { file ->
                    if (file.isFile) {
                        file.delete()
                    }
                }
            }
            runCatching {
                _recordsFlow.value.forEach { rec ->
                    File(rec.encryptedFilePath).delete()
                }
                _pausedRecordsFlow.value.forEach { rec ->
                    File(rec.rawPartPath).delete()
                }
            }
            runCatching {
                if (indexFile.exists()) indexFile.delete()
                File(baseDir, "downloads_index.json.tmp").delete()
                if (pausedFile.exists()) pausedFile.delete()
                File(baseDir, "downloads_paused.json.tmp").delete()
            }
            _recordsFlow.value = emptyList()
            _pausedRecordsFlow.value = emptyList()
        }
    }

    private inline fun <reified T> readJsonList(file: File): List<T> {
        if (!file.exists()) return emptyList()
        return runCatching {
            val raw = file.readText()
            if (raw.isBlank()) emptyList()
            else json.decodeFromString<List<T>>(raw)
        }.getOrDefault(emptyList())
    }

    private fun writeAtomicJson(targetFile: File, tempName: String, encoded: String) {
        baseDir.mkdirs()
        val tempFile = File(baseDir, tempName)
        tempFile.writeText(encoded)
        if (targetFile.exists()) {
            targetFile.delete()
        }
        tempFile.renameTo(targetFile)
    }
}
