package com.melodia.app.presentation.admin

import com.melodia.app.domain.model.Song
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter

object AdminCatalogValidator {
    fun parseReleaseDateMillis(raw: String, zoneId: ZoneId = ZoneId.systemDefault()): Result<Long?> =
        ArtistStudioValidator.parseReleaseDateMillis(raw, zoneId)

    fun validateSongInput(
        title: String,
        artist: String,
        durationSec: Int,
        audioUrl: String,
        coverUrl: String
    ): String? = ArtistStudioValidator.validateSongInput(title, artist, durationSec, audioUrl, coverUrl)
}

object ArtistStudioValidator {
    private val dateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")
    private val dateFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd")

    private fun isValidHttpUrl(url: String): Boolean =
        url.startsWith("https://") || url.startsWith("http://")

    fun parseReleaseDateMillis(raw: String, zoneId: ZoneId = ZoneId.systemDefault()): Result<Long?> {
        val clean = raw.trim()
        if (clean.isEmpty()) return Result.success(null)

        return runCatching {
            when {
                clean.contains("T") -> LocalDateTime.parse(clean).atZone(zoneId).toInstant().toEpochMilli()
                clean.contains(" ") -> LocalDateTime.parse(clean, dateTimeFormatter).atZone(zoneId).toInstant().toEpochMilli()
                else -> LocalDate.parse(clean).atStartOfDay(zoneId).toInstant().toEpochMilli()
            }
        }.recoverCatching {
            throw IllegalArgumentException("Release date must use YYYY-MM-DD or YYYY-MM-DD HH:mm")
        }
    }

    fun formatReleaseDateMillis(epochMs: Long?, zoneId: ZoneId = ZoneId.systemDefault()): String {
        if (epochMs == null) return ""
        val ldt = Instant.ofEpochMilli(epochMs).atZone(zoneId).toLocalDateTime()
        return if (ldt.hour == 0 && ldt.minute == 0) {
            ldt.format(dateFormatter)
        } else {
            ldt.format(dateTimeFormatter)
        }
    }

    fun validateSongInput(
        title: String,
        artist: String,
        durationSec: Int,
        audioUrl: String,
        coverUrl: String
    ): String? {
        val cleanTitle = title.trim()
        if (cleanTitle.isEmpty()) return "Title is required"
        if (cleanTitle.length > 200) return "Title must be 200 characters or fewer"

        val cleanArtist = artist.trim()
        if (cleanArtist.isEmpty()) return "Artist is required"
        if (cleanArtist.length > 200) return "Artist must be 200 characters or fewer"

        if (durationSec <= 0) return "Duration must be greater than 0 seconds"
        if (durationSec > 86400) return "Duration must be 86400 seconds or fewer"

        val cleanAudio = audioUrl.trim()
        if (!isValidHttpUrl(cleanAudio)) {
            return "Audio URL must start with http:// or https://"
        }
        if (cleanAudio.length > 2048) {
            return "Audio URL must be 2048 characters or fewer"
        }

        val cleanCover = coverUrl.trim()
        if (cleanCover.isNotEmpty() && !isValidHttpUrl(cleanCover)) {
            return "Cover URL must start with http:// or https://"
        }
        if (cleanCover.length > 2048) {
            return "Cover URL must be 2048 characters or fewer"
        }
        return null
    }

    fun canArtistModifySong(song: Song, currentUid: String, artistId: String): Boolean {
        if (currentUid.isBlank() || artistId.isBlank()) return false
        if (song.artistId != artistId) return false
        val owner = song.ownerUid
        return owner.isNullOrBlank() || owner == currentUid
    }

    fun canDeleteAlbum(albumId: String, allSongs: List<Song>): Boolean {
        if (albumId.isBlank()) return false
        return allSongs.none { it.albumId == albumId }
    }

    fun filterCascadableSongs(songs: List<Song>, artistId: String, currentUid: String): List<Song> =
        songs.filter { canArtistModifySong(it, currentUid, artistId) }

    fun buildCascadedArtistNames(
        song: Song,
        artistId: String,
        previousArtistName: String,
        newArtistName: String
    ): Pair<String, List<String>> {
        val cleanName = newArtistName.trim()
        val updatedArtists = if (song.artists.size > 1) {
            val idx = song.artistIds.indexOf(artistId)
            if (idx in song.artists.indices) {
                song.artists.toMutableList().apply { set(idx, cleanName) }.toList()
            } else {
                song.artists.map { existing ->
                    if (existing.equals(previousArtistName, ignoreCase = true)) cleanName else existing
                }
            }
        } else {
            listOf(cleanName)
        }
        val displayArtist = updatedArtists.joinToString(", ").take(200).ifBlank { cleanName }
        return displayArtist to updatedArtists
    }

    fun validateAlbumInput(
        title: String,
        releaseYear: Int,
        coverUrl: String,
        recordLabel: String
    ): String? {
        val cleanTitle = title.trim()
        if (cleanTitle.isEmpty()) return "Album title is required"
        if (cleanTitle.length > 200) return "Album title must be 200 characters or fewer"
        if (releaseYear !in 1900..2100) return "Release year must be between 1900 and 2100"

        val cleanCover = coverUrl.trim()
        if (cleanCover.isNotEmpty() && !isValidHttpUrl(cleanCover)) {
            return "Cover URL must start with http:// or https://"
        }
        if (cleanCover.length > 2048) {
            return "Cover URL must be 2048 characters or fewer"
        }
        if (recordLabel.trim().length > 200) {
            return "Record label must be 200 characters or fewer"
        }
        return null
    }

    fun validateArtistProfileInput(
        name: String,
        bio: String,
        imageUrl: String
    ): String? {
        val cleanName = name.trim()
        if (cleanName.isEmpty()) return "Artist name is required"
        if (cleanName.length > 200) return "Artist name must be 200 characters or fewer"
        if (bio.trim().length > 5000) return "Bio must be 5000 characters or fewer"

        val cleanImage = imageUrl.trim()
        if (cleanImage.isNotEmpty() && !isValidHttpUrl(cleanImage)) {
            return "Image URL must start with http:// or https://"
        }
        if (cleanImage.length > 2048) {
            return "Image URL must be 2048 characters or fewer"
        }
        return null
    }
}
