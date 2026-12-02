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

class LocalDownloadStore(
    private val baseDir: File,
    userScoped: Boolean = false,
    initialUserId: String? = null
) {

    companion object {
        private const val UNSCOPED_KEY = "__unscoped__"
        private val SANITIZE_REGEX = Regex("[^a-zA-Z0-9._-]")
        private val instances = mutableMapOf<String, LocalDownloadStore>()

        fun getInstance(
            baseDir: File,
            userScoped: Boolean = false,
            initialUserId: String? = null
        ): LocalDownloadStore {
            val key = runCatching { baseDir.canonicalPath }.getOrDefault(baseDir.absolutePath)
            return synchronized(instances) {
                val existing = instances[key]
                if (existing != null) {
                    if (userScoped && !existing.isUserScoped) {
                        existing.enableUserScoping(initialUserId)
                    } else if (userScoped && existing.currentActiveUserId() == null && !initialUserId.isNullOrBlank()) {
                        existing.setActiveUser(initialUserId)
                    }
                    existing
                } else {
                    LocalDownloadStore(baseDir, userScoped, initialUserId).also { instances[key] = it }
                }
            }
        }

        private fun sanitizeUserId(userId: String): String =
            userId.trim().replace(SANITIZE_REGEX, "_").ifBlank { "_" }
    }

    private val json = Json { ignoreUnknownKeys = true; prettyPrint = false }
    private val lock = Any()

    @Volatile
    private var isUserScoped: Boolean = userScoped

    @Volatile
    private var activeUserId: String? = initialUserId?.takeIf { it.isNotBlank() }

    private val _recordsFlow = MutableStateFlow<List<DownloadedSongRecord>>(emptyList())
    val recordsFlow: StateFlow<List<DownloadedSongRecord>> = _recordsFlow.asStateFlow()

    private val _pausedRecordsFlow = MutableStateFlow<List<PausedDownloadRecord>>(emptyList())
    val pausedRecordsFlow: StateFlow<List<PausedDownloadRecord>> = _pausedRecordsFlow.asStateFlow()

    private val deletedByUser = mutableMapOf<String, MutableSet<String>>()
    private val generationByUser = mutableMapOf<String, Long>()
    private var activeScopeLoaded: Boolean = false

    init {
        baseDir.mkdirs()
        synchronized(lock) {
            reloadActiveScopeLocked()
        }
    }

    fun currentActiveUserId(): String? = activeUserId

    private fun enableUserScoping(initialUserId: String?) {
        synchronized(lock) {
            if (isUserScoped) return
            isUserScoped = true
            activeUserId = initialUserId?.takeIf { it.isNotBlank() }
            activeScopeLoaded = false
            reloadActiveScopeLocked()
        }
    }

    /**
     * Switches the active user download scope. When [userId] is null (signed out or Guest),
     * live download flows emit empty lists while leaving each account's persisted files intact.
     */
    fun setActiveUser(userId: String?) {
        val normalized = userId?.takeIf { it.isNotBlank() }
        synchronized(lock) {
            if (!isUserScoped) return
            if (activeScopeLoaded && activeUserId == normalized) {
                return
            }
            activeUserId = normalized
            reloadActiveScopeLocked()
        }
    }

    private fun userKey(userId: String?): String {
        if (!isUserScoped) return UNSCOPED_KEY
        val clean = userId?.takeIf { it.isNotBlank() } ?: return ""
        return sanitizeUserId(clean)
    }

    private fun scopeDirFor(userId: String?): File? {
        if (!isUserScoped) return baseDir
        val clean = userId?.takeIf { it.isNotBlank() } ?: return null
        return File(File(baseDir, "users"), sanitizeUserId(clean)).apply { mkdirs() }
    }

    private fun indexFileIn(scopeDir: File): File = File(scopeDir, "downloads_index.json")

    private fun pausedFileIn(scopeDir: File): File = File(scopeDir, "downloads_paused.json")

    private fun downloadsDirIn(scopeDir: File): File = File(scopeDir, "files").apply { mkdirs() }

    private fun reloadActiveScopeLocked() {
        activeScopeLoaded = true
        val scopeDir = scopeDirFor(activeUserId)
        if (scopeDir == null) {
            _recordsFlow.value = emptyList()
            _pausedRecordsFlow.value = emptyList()
            return
        }
        if (isUserScoped) {
            migrateLegacyRootLocked(scopeDir)
        }
        _recordsFlow.value = readJsonList(indexFileIn(scopeDir))
        _pausedRecordsFlow.value = readJsonList(pausedFileIn(scopeDir))
    }

    /**
     * One-time migration of legacy unscoped files (`melodia_downloads/downloads_index.json` + `files/`)
     * into the first signed-in user's scoped folder so existing offline downloads are preserved.
     */
    private fun migrateLegacyRootLocked(targetScopeDir: File) {
        val legacyIndex = File(baseDir, "downloads_index.json")
        val legacyPaused = File(baseDir, "downloads_paused.json")
        val legacyFilesDir = File(baseDir, "files")
        if (!legacyIndex.exists() && !legacyPaused.exists() && !legacyFilesDir.exists()) return

        val targetIndex = indexFileIn(targetScopeDir)
        if (!targetIndex.exists() && legacyIndex.exists()) {
            val targetFilesDir = downloadsDirIn(targetScopeDir)
            val legacyRecords = readJsonList<DownloadedSongRecord>(legacyIndex)
            val migrated = legacyRecords.map { rec ->
                val src = File(rec.encryptedFilePath).takeIf { it.exists() }
                    ?: File(legacyFilesDir, "${rec.songId}.enc")
                val dst = File(targetFilesDir, "${rec.songId}.enc")
                if (src.exists() && src.canonicalPath != dst.canonicalPath) {
                    if (!src.renameTo(dst)) {
                        runCatching {
                            src.copyTo(dst, overwrite = true)
                            src.delete()
                        }
                    }
                }
                rec.copy(encryptedFilePath = dst.absolutePath)
            }
            writeAtomicJson(targetScopeDir, "downloads_index.json", "downloads_index.json.tmp", json.encodeToString(migrated))
        }

        runCatching { legacyIndex.delete() }
        runCatching { File(baseDir, "downloads_index.json.tmp").delete() }
        runCatching { legacyPaused.delete() }
        runCatching { File(baseDir, "downloads_paused.json.tmp").delete() }
        runCatching {
            legacyFilesDir.listFiles()?.forEach { file ->
                if (file.isFile) file.delete()
            }
            if (legacyFilesDir.exists() && legacyFilesDir.listFiles().isNullOrEmpty()) {
                legacyFilesDir.delete()
            }
        }
    }

    fun downloadsDir(): File = downloadsDirForUser(activeUserId)
        ?: File(baseDir, "files").apply { mkdirs() }

    fun downloadsDirForUser(userId: String? = activeUserId): File? {
        val scopeDir = scopeDirFor(userId) ?: return null
        return downloadsDirIn(scopeDir)
    }

    fun rawPartFile(songId: String, userId: String? = activeUserId): File =
        File(downloadsDirForUser(userId) ?: File(baseDir, "files").apply { mkdirs() }, "$songId.raw.part")

    fun currentGeneration(userId: String? = activeUserId): Long = synchronized(lock) {
        val key = userKey(userId)
        generationByUser[key] ?: 0L
    }

    fun markDeleted(songId: String, userId: String? = activeUserId) {
        synchronized(lock) {
            val key = userKey(userId)
            if (isUserScoped && key.isEmpty()) return
            deletedByUser.getOrPut(key) { mutableSetOf() }.add(songId)
        }
    }

    fun clearDeletedMark(songId: String, userId: String? = activeUserId) {
        synchronized(lock) {
            val key = userKey(userId)
            deletedByUser[key]?.remove(songId)
        }
    }

    fun isDeleted(songId: String, userId: String? = activeUserId): Boolean = synchronized(lock) {
        val key = userKey(userId)
        deletedByUser[key]?.contains(songId) == true
    }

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
            val scopeDir = scopeDirFor(activeUserId) ?: return
            val updated = _recordsFlow.value.filterNot { it.songId == record.songId } + record
            writeAtomicJson(scopeDir, "downloads_index.json", "downloads_index.json.tmp", json.encodeToString(updated))
            _recordsFlow.value = updated
        }
    }

    /**
     * Atomically verifies that [record] was neither deleted nor invalidated by a logout/clear
     * ([expectedGeneration]) before persisting it and clearing any matching paused task.
     */
    fun saveRecordIfActive(
        record: DownloadedSongRecord,
        expectedGeneration: Long,
        userId: String? = activeUserId
    ): Boolean {
        synchronized(lock) {
            val key = userKey(userId)
            if (isUserScoped && key.isEmpty()) return false
            val scopeDir = scopeDirFor(userId) ?: return false
            val currentGen = generationByUser[key] ?: 0L
            if (deletedByUser[key]?.contains(record.songId) == true || currentGen != expectedGeneration) {
                return false
            }

            val isActiveTarget = !isUserScoped || key == userKey(activeUserId)
            val currentRecords = if (isActiveTarget) _recordsFlow.value else readJsonList(indexFileIn(scopeDir))
            val updatedRecords = currentRecords.filterNot { it.songId == record.songId } + record
            writeAtomicJson(scopeDir, "downloads_index.json", "downloads_index.json.tmp", json.encodeToString(updatedRecords))
            if (isActiveTarget) {
                _recordsFlow.value = updatedRecords
            }

            val currentPaused = if (isActiveTarget) _pausedRecordsFlow.value else readJsonList(pausedFileIn(scopeDir))
            val updatedPaused = currentPaused.filterNot { it.songId == record.songId }
            if (updatedPaused.size != currentPaused.size) {
                writeAtomicJson(scopeDir, "downloads_paused.json", "downloads_paused.json.tmp", json.encodeToString(updatedPaused))
                if (isActiveTarget) {
                    _pausedRecordsFlow.value = updatedPaused
                }
            }
            return true
        }
    }

    fun savePausedTask(record: PausedDownloadRecord, userId: String? = activeUserId) {
        synchronized(lock) {
            val key = userKey(userId)
            if (isUserScoped && key.isEmpty()) return
            val scopeDir = scopeDirFor(userId) ?: return
            val isActiveTarget = !isUserScoped || key == userKey(activeUserId)
            val currentPaused = if (isActiveTarget) _pausedRecordsFlow.value else readJsonList(pausedFileIn(scopeDir))
            val updated = currentPaused.filterNot { it.songId == record.songId } + record
            writeAtomicJson(scopeDir, "downloads_paused.json", "downloads_paused.json.tmp", json.encodeToString(updated))
            if (isActiveTarget) {
                _pausedRecordsFlow.value = updated
            }
        }
    }

    /**
     * Removes paused task metadata without deleting the `.raw.part` partial file.
     */
    fun removePausedTask(songId: String, userId: String? = activeUserId) {
        synchronized(lock) {
            val key = userKey(userId)
            if (isUserScoped && key.isEmpty()) return
            val scopeDir = scopeDirFor(userId) ?: return
            val isActiveTarget = !isUserScoped || key == userKey(activeUserId)
            val currentPaused = if (isActiveTarget) _pausedRecordsFlow.value else readJsonList(pausedFileIn(scopeDir))
            val updated = currentPaused.filterNot { it.songId == songId }
            if (updated.size != currentPaused.size) {
                writeAtomicJson(scopeDir, "downloads_paused.json", "downloads_paused.json.tmp", json.encodeToString(updated))
                if (isActiveTarget) {
                    _pausedRecordsFlow.value = updated
                }
            }
        }
    }

    fun deleteRecord(songId: String) {
        synchronized(lock) {
            val key = userKey(activeUserId)
            if (isUserScoped && key.isEmpty()) return
            val scopeDir = scopeDirFor(activeUserId) ?: return
            deletedByUser.getOrPut(key) { mutableSetOf() }.add(songId)

            val target = _recordsFlow.value.find { it.songId == songId }
            if (target != null) {
                runCatching { File(target.encryptedFilePath).delete() }
            }
            val pausedTarget = _pausedRecordsFlow.value.find { it.songId == songId }
            if (pausedTarget != null) {
                runCatching { File(pausedTarget.rawPartPath).delete() }
            }
            val dir = downloadsDirIn(scopeDir)
            runCatching {
                File(dir, "$songId.enc").delete()
                File(dir, "$songId.enc.tmp").delete()
                File(dir, "$songId.enc.part").delete()
                File(dir, "$songId.raw.part").delete()
            }

            val updatedRecords = _recordsFlow.value.filterNot { it.songId == songId }
            writeAtomicJson(scopeDir, "downloads_index.json", "downloads_index.json.tmp", json.encodeToString(updatedRecords))
            _recordsFlow.value = updatedRecords

            val updatedPaused = _pausedRecordsFlow.value.filterNot { it.songId == songId }
            writeAtomicJson(scopeDir, "downloads_paused.json", "downloads_paused.json.tmp", json.encodeToString(updatedPaused))
            _pausedRecordsFlow.value = updatedPaused
        }
    }

    /**
     * Deletes only transient in-progress/paused download artifacts (`.raw.part`, `.enc.tmp`,
     * `.enc.part`, and `downloads_paused.json`) for [userId] on logout, bumping the user's
     * generation counter while preserving completed `.enc` tracks and `downloads_index.json`.
     */
    fun clearTransientForUser(userId: String? = activeUserId) {
        synchronized(lock) {
            val key = userKey(userId)
            if (isUserScoped && key.isEmpty()) return
            val scopeDir = scopeDirFor(userId) ?: return
            generationByUser[key] = (generationByUser[key] ?: 0L) + 1L
            deletedByUser[key]?.clear()

            val dir = downloadsDirIn(scopeDir)
            runCatching {
                dir.listFiles()?.forEach { file ->
                    if (file.isFile && (
                            file.name.endsWith(".raw.part") ||
                                file.name.endsWith(".enc.tmp") ||
                                file.name.endsWith(".enc.part")
                            )
                    ) {
                        file.delete()
                    }
                }
            }
            val isActiveTarget = !isUserScoped || key == userKey(activeUserId)
            if (isActiveTarget) {
                runCatching {
                    _pausedRecordsFlow.value.forEach { rec ->
                        File(rec.rawPartPath).delete()
                    }
                }
            }
            runCatching {
                val pausedFile = pausedFileIn(scopeDir)
                if (pausedFile.exists()) pausedFile.delete()
                File(scopeDir, "downloads_paused.json.tmp").delete()
            }
            if (isActiveTarget) {
                _pausedRecordsFlow.value = emptyList()
            }
        }
    }

    /**
     * Deletes all downloaded encrypted files, partial files, paused records, and indexes
     * for the current scope.
     */
    fun clearAll() {
        synchronized(lock) {
            val key = userKey(activeUserId)
            if (isUserScoped && key.isEmpty()) return
            val scopeDir = scopeDirFor(activeUserId) ?: return
            generationByUser[key] = (generationByUser[key] ?: 0L) + 1L
            deletedByUser[key]?.clear()

            runCatching {
                downloadsDirIn(scopeDir).listFiles()?.forEach { file ->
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
                val idx = indexFileIn(scopeDir)
                if (idx.exists()) idx.delete()
                File(scopeDir, "downloads_index.json.tmp").delete()
                val paused = pausedFileIn(scopeDir)
                if (paused.exists()) paused.delete()
                File(scopeDir, "downloads_paused.json.tmp").delete()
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

    private fun writeAtomicJson(scopeDir: File, fileName: String, tempName: String, encoded: String) {
        scopeDir.mkdirs()
        val targetFile = File(scopeDir, fileName)
        val tempFile = File(scopeDir, tempName)
        tempFile.writeText(encoded)
        if (targetFile.exists()) {
            targetFile.delete()
        }
        tempFile.renameTo(targetFile)
    }
}
