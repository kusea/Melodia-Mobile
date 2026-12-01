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

    fun requiredNetworkType(isWifiOnly: Boolean): NetworkType =
        if (isWifiOnly) NetworkType.UNMETERED else NetworkType.CONNECTED

    fun canUserDownload(isAuthenticated: Boolean, isGuest: Boolean): Boolean =
        isAuthenticated && !isGuest

    fun determineEnqueueOutcome(
        isAuthenticated: Boolean,
        isGuest: Boolean,
        alreadyDownloaded: Boolean,
        freeBytes: Long,
        isWifiOnly: Boolean,
        isOnUnmeteredNetwork: Boolean
    ): DownloadEnqueueOutcome {
        if (!canUserDownload(isAuthenticated, isGuest)) return DownloadEnqueueOutcome.GUEST_BLOCKED
        if (alreadyDownloaded) return DownloadEnqueueOutcome.ALREADY_DOWNLOADED
        if (!hasSufficientStorage(freeBytes)) return DownloadEnqueueOutcome.INSUFFICIENT_STORAGE
        if (isWifiOnly && !isOnUnmeteredNetwork) return DownloadEnqueueOutcome.WAITING_FOR_WIFI
        return DownloadEnqueueOutcome.QUEUED
    }
}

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

    private val lock = Any()
    private val _recordsFlow = MutableStateFlow<List<DownloadedSongRecord>>(emptyList())
    val recordsFlow: StateFlow<List<DownloadedSongRecord>> = _recordsFlow.asStateFlow()

    init {
        baseDir.mkdirs()
        _recordsFlow.value = readFromDisk()
    }

    fun downloadsDir(): File = File(baseDir, "files").apply { mkdirs() }

    fun getAllRecords(): List<DownloadedSongRecord> = _recordsFlow.value

    fun getLocalFilePath(songId: String): String? {
        val rec = _recordsFlow.value.find { it.songId == songId } ?: return null
        val file = File(rec.encryptedFilePath)
        return if (file.exists()) file.absolutePath else null
    }

    fun totalMelodiaBytes(): Long = _recordsFlow.value.sumOf { it.sizeBytes }

    fun saveRecord(record: DownloadedSongRecord) {
        synchronized(lock) {
            val updated = _recordsFlow.value.filterNot { it.songId == record.songId } + record
            writeToDisk(updated)
            _recordsFlow.value = updated
        }
    }

    fun deleteRecord(songId: String) {
        synchronized(lock) {
            val target = _recordsFlow.value.find { it.songId == songId }
            if (target != null) {
                runCatching { File(target.encryptedFilePath).delete() }
            }
            val updated = _recordsFlow.value.filterNot { it.songId == songId }
            writeToDisk(updated)
            _recordsFlow.value = updated
        }
    }

    /**
     * Deletes all downloaded encrypted files, partial files, and the index on logout.
     */
    fun clearAll() {
        synchronized(lock) {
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
            }
            runCatching {
                if (indexFile.exists()) {
                    indexFile.delete()
                }
                File(baseDir, "downloads_index.json.tmp").delete()
            }
            _recordsFlow.value = emptyList()
        }
    }

    private fun readFromDisk(): List<DownloadedSongRecord> {
        if (!indexFile.exists()) return emptyList()
        return runCatching {
            val raw = indexFile.readText()
            if (raw.isBlank()) emptyList()
            else json.decodeFromString<List<DownloadedSongRecord>>(raw)
        }.getOrDefault(emptyList())
    }

    private fun writeToDisk(records: List<DownloadedSongRecord>) {
        baseDir.mkdirs()
        val tempFile = File(baseDir, "downloads_index.json.tmp")
        tempFile.writeText(json.encodeToString(records))
        if (indexFile.exists()) {
            indexFile.delete()
        }
        tempFile.renameTo(indexFile)
    }
}
