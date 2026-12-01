package com.melodia.app.data.local.preferences

import com.melodia.app.domain.model.Song
import com.melodia.app.domain.model.SongCredit
import com.melodia.app.domain.repository.RepeatMode
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File

@Serializable
data class PersistedSongCredit(
    val name: String,
    val role: String,
    val artistId: String? = null
) {
    fun toDomain(): SongCredit = SongCredit(
        name = name,
        role = role,
        artistId = artistId
    )

    companion object {
        fun fromDomain(credit: SongCredit): PersistedSongCredit = PersistedSongCredit(
            name = credit.name,
            role = credit.role,
            artistId = credit.artistId
        )
    }
}

@Serializable
data class PersistedSong(
    val id: String,
    val title: String,
    val artist: String,
    val artistId: String,
    val album: String,
    val albumId: String,
    val durationSec: Int,
    val audioUrl: String,
    val coverUrl: String,
    val isLossless: Boolean = true,
    val bitrateKbps: Int = 320,
    val isDownloaded: Boolean = false,
    val isFavorite: Boolean = false,
    val lyrics: String? = null,
    val playCount: Long = 0L,
    val releaseDateMs: Long? = null,
    val genreIds: List<String> = emptyList(),
    val genres: List<String> = emptyList(),
    val artistIds: List<String> = emptyList(),
    val artists: List<String> = emptyList(),
    val credits: List<PersistedSongCredit> = emptyList()
) {
    fun toSong(): Song = Song(
        id = id,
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
        isDownloaded = isDownloaded,
        isFavorite = isFavorite,
        lyrics = lyrics,
        playCount = playCount,
        releaseDateMs = releaseDateMs,
        genreIds = genreIds,
        genres = genres,
        artistIds = artistIds,
        artists = artists,
        credits = credits.map(PersistedSongCredit::toDomain)
    )

    companion object {
        fun fromSong(song: Song): PersistedSong = PersistedSong(
            id = song.id,
            title = song.title,
            artist = song.artist,
            artistId = song.artistId,
            album = song.album,
            albumId = song.albumId,
            durationSec = song.durationSec,
            audioUrl = song.audioUrl,
            coverUrl = song.coverUrl,
            isLossless = song.isLossless,
            bitrateKbps = song.bitrateKbps,
            isDownloaded = song.isDownloaded,
            isFavorite = song.isFavorite,
            lyrics = song.lyrics,
            playCount = song.playCount,
            releaseDateMs = song.releaseDateMs,
            genreIds = song.genreIds,
            genres = song.genres,
            artistIds = song.artistIds,
            artists = song.artists,
            credits = song.credits.map(PersistedSongCredit::fromDomain)
        )
    }
}

@Serializable
data class PersistedPlaybackQueue(
    val queue: List<PersistedSong>,
    val originalQueue: List<PersistedSong>,
    val currentSongId: String?,
    val isShuffleEnabled: Boolean,
    val repeatMode: RepeatMode
)

/**
 * Atomically persists and restores the active playback queue snapshot to `playback_queue.json`.
 */
class PlaybackQueueStore(private val baseDir: File) {

    private val lock = Any()
    private val json = Json { ignoreUnknownKeys = true; prettyPrint = false }
    private val queueFile: File
        get() = File(baseDir, "playback_queue.json")
    private val tempFile: File
        get() = File(baseDir, "playback_queue.json.tmp")

    fun save(snapshot: PersistedPlaybackQueue) {
        synchronized(lock) {
            baseDir.mkdirs()
            val encoded = json.encodeToString(snapshot)
            tempFile.writeText(encoded)
            if (queueFile.exists()) {
                queueFile.delete()
            }
            if (!tempFile.renameTo(queueFile)) {
                tempFile.copyTo(queueFile, overwrite = true)
                tempFile.delete()
            }
        }
    }

    fun load(): PersistedPlaybackQueue? {
        synchronized(lock) {
            if (!queueFile.exists()) return null
            return runCatching {
                val raw = queueFile.readText()
                if (raw.isBlank()) null else json.decodeFromString<PersistedPlaybackQueue>(raw)
            }.getOrNull()
        }
    }

    fun clear() {
        synchronized(lock) {
            runCatching {
                if (queueFile.exists()) {
                    queueFile.delete()
                }
                if (tempFile.exists()) {
                    tempFile.delete()
                }
            }
        }
    }
}
