package com.melodia.app.presentation.admin

import com.melodia.app.domain.model.Song
import java.security.MessageDigest
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

object AdminCatalogValidator {
    fun parseReleaseDateMillis(raw: String, zoneId: ZoneId = ZoneId.systemDefault()): Result<Long?> =
        ArtistStudioValidator.parseReleaseDateMillis(raw, zoneId)

    fun validateSongInput(
        title: String,
        artist: String,
        durationSec: Int,
        audioUrl: String,
        coverUrl: String,
        album: String = "",
        albumId: String = "",
        lyrics: String? = null,
        genreIds: List<String> = emptyList(),
        genres: List<String> = emptyList()
    ): String? = ArtistStudioValidator.validateSongInput(
        title = title,
        artist = artist,
        durationSec = durationSec,
        audioUrl = audioUrl,
        coverUrl = coverUrl,
        album = album,
        albumId = albumId,
        lyrics = lyrics,
        genreIds = genreIds,
        genres = genres
    )
}

object ArtistStudioValidator {
    const val MAX_TITLE_LENGTH = 200
    const val MAX_ARTIST_LENGTH = 200
    const val MAX_ALBUM_LENGTH = 200
    const val MAX_ALBUM_ID_LENGTH = 100
    const val MAX_DURATION_SEC = 86400
    const val MAX_URL_LENGTH = 2048
    const val MAX_LYRICS_LENGTH = 20_000
    const val MAX_GENRE_COUNT = 20
    const val MAX_BIO_LENGTH = 5000
    const val MAX_RECORD_LABEL_LENGTH = 200

    private const val ALBUM_ID_PREFIX = "alb_"
    private const val ALBUM_HASH_HEX_LENGTH = 8
    private val nonSlugRegex = Regex("[^a-z0-9]+")

    private val dateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")
    private val dateFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd")

    private fun isValidHttpUrl(url: String): Boolean =
        url.startsWith("https://") || url.startsWith("http://")

    private fun shortSha256Hex(value: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(value.toByteArray(Charsets.UTF_8))
        return digest.take(4).joinToString("") { "%02x".format(it) }
    }

    /**
     * Generates a deterministic, Firestore-safe album document/field ID bounded to
     * [MAX_ALBUM_ID_LENGTH] characters, appending a short hash suffix when truncated
     * or when non-ASCII characters are stripped so distinct long titles stay unique.
     */
    fun buildAlbumId(albumName: String): String {
        val clean = albumName.trim()
        if (clean.isEmpty()) return "${ALBUM_ID_PREFIX}single"
        val slug = clean.lowercase(Locale.ROOT).replace(nonSlugRegex, "_").trim('_')
        if (slug.isEmpty()) {
            return "${ALBUM_ID_PREFIX}${shortSha256Hex(clean)}"
        }
        val fullCandidate = "$ALBUM_ID_PREFIX$slug"
        if (fullCandidate.length <= MAX_ALBUM_ID_LENGTH) {
            return fullCandidate
        }
        val hashSuffix = "_${shortSha256Hex(clean)}"
        val maxSlugLength = (MAX_ALBUM_ID_LENGTH - ALBUM_ID_PREFIX.length - hashSuffix.length).coerceAtLeast(1)
        val truncatedSlug = slug.take(maxSlugLength).trimEnd('_')
        return if (truncatedSlug.isEmpty()) {
            "${ALBUM_ID_PREFIX}${shortSha256Hex(clean)}"
        } else {
            "$ALBUM_ID_PREFIX$truncatedSlug$hashSuffix"
        }
    }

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
        coverUrl: String,
        album: String = "",
        albumId: String = "",
        lyrics: String? = null,
        genreIds: List<String> = emptyList(),
        genres: List<String> = emptyList()
    ): String? {
        val cleanTitle = title.trim()
        if (cleanTitle.isEmpty()) return "Title is required"
        if (cleanTitle.length > MAX_TITLE_LENGTH) return "Title must be $MAX_TITLE_LENGTH characters or fewer"

        val cleanArtist = artist.trim()
        if (cleanArtist.isEmpty()) return "Artist is required"
        if (cleanArtist.length > MAX_ARTIST_LENGTH) return "Artist must be $MAX_ARTIST_LENGTH characters or fewer"

        val cleanAlbum = album.trim()
        if (cleanAlbum.length > MAX_ALBUM_LENGTH) return "Album name must be $MAX_ALBUM_LENGTH characters or fewer"

        val cleanAlbumId = albumId.trim()
        if (cleanAlbumId.length > MAX_ALBUM_ID_LENGTH) return "Album ID must be $MAX_ALBUM_ID_LENGTH characters or fewer"

        if (durationSec <= 0) return "Duration must be greater than 0 seconds"
        if (durationSec > MAX_DURATION_SEC) return "Duration must be $MAX_DURATION_SEC seconds or fewer"

        val cleanAudio = audioUrl.trim()
        if (!isValidHttpUrl(cleanAudio)) {
            return "Audio URL must start with http:// or https://"
        }
        if (cleanAudio.length > MAX_URL_LENGTH) {
            return "Audio URL must be $MAX_URL_LENGTH characters or fewer"
        }

        val cleanCover = coverUrl.trim()
        if (cleanCover.isNotEmpty() && !isValidHttpUrl(cleanCover)) {
            return "Cover URL must start with http:// or https://"
        }
        if (cleanCover.length > MAX_URL_LENGTH) {
            return "Cover URL must be $MAX_URL_LENGTH characters or fewer"
        }

        val cleanLyrics = lyrics?.trim()
        if (cleanLyrics != null && cleanLyrics.length > MAX_LYRICS_LENGTH) {
            return "Lyrics must be $MAX_LYRICS_LENGTH characters or fewer"
        }

        if (genreIds.size > MAX_GENRE_COUNT || genres.size > MAX_GENRE_COUNT) {
            return "Select $MAX_GENRE_COUNT genres or fewer"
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
