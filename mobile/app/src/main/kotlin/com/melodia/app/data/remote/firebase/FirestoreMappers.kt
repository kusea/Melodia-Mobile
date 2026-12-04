package com.melodia.app.data.remote.firebase

import com.google.firebase.Timestamp
import com.melodia.app.domain.model.Album
import com.melodia.app.domain.model.Artist
import com.melodia.app.domain.model.Genre
import com.melodia.app.domain.model.Playlist
import com.melodia.app.domain.model.Song
import com.melodia.app.domain.model.SongCredit
import java.util.Date

object FirestoreMappers {

    fun songFromMap(
        id: String,
        data: Map<String, Any?>,
        isFavorite: Boolean = false,
        isDownloaded: Boolean = false
    ): Song {
        val releaseDateMs = when (val raw = data["releaseDate"]) {
            is Timestamp -> raw.toDate().time
            is Date -> raw.time
            is Number -> raw.toLong()
            else -> null
        }
        val genreIds = (data["genreIds"] as? List<*>)?.filterIsInstance<String>().orEmpty()
        val genres = (data["genres"] as? List<*>)?.filterIsInstance<String>().orEmpty()
        val rawArtist = data["artist"] as? String ?: "Unknown Artist"
        val rawArtistId = data["artistId"] as? String ?: ""
        val artistIds = (data["artistIds"] as? List<*>)
            ?.filterIsInstance<String>()
            ?.map { it.trim() }
            ?.filter { it.isNotEmpty() }
            .orEmpty()
            .ifEmpty { if (rawArtistId.isNotBlank()) listOf(rawArtistId) else emptyList() }
        val artists = (data["artists"] as? List<*>)
            ?.filterIsInstance<String>()
            ?.map { it.trim() }
            ?.filter { it.isNotEmpty() }
            .orEmpty()
            .ifEmpty {
                if (rawArtist.isNotBlank() && rawArtist != "Unknown Artist") {
                    rawArtist.split(",").map { it.trim() }.filter { it.isNotEmpty() }
                } else {
                    emptyList()
                }
            }
        val effectiveArtist = if (artists.isNotEmpty()) artists.joinToString(", ") else rawArtist
        val effectiveArtistId = rawArtistId.ifBlank { artistIds.firstOrNull().orEmpty() }
        val credits = (data["credits"] as? List<*>)
            ?.mapNotNull { raw ->
                val map = raw as? Map<*, *> ?: return@mapNotNull null
                val name = (map["name"] as? String)?.trim().orEmpty()
                if (name.isEmpty()) return@mapNotNull null
                val role = (map["role"] as? String)?.trim().orEmpty().ifBlank { "Contributor" }
                val creditArtistId = (map["artistId"] as? String)?.trim()?.takeIf { it.isNotEmpty() }
                SongCredit(
                    name = name,
                    role = role,
                    artistId = creditArtistId
                )
            }
            .orEmpty()
        return Song(
            id = id,
            title = data["title"] as? String ?: "Unknown Title",
            artist = effectiveArtist,
            artistId = effectiveArtistId,
            album = data["album"] as? String ?: "Single",
            albumId = data["albumId"] as? String ?: "",
            durationSec = (data["durationSec"] as? Number)?.toInt() ?: 0,
            audioUrl = data["audioUrl"] as? String ?: "",
            coverUrl = data["coverUrl"] as? String ?: "",
            isLossless = data["isLossless"] as? Boolean ?: true,
            bitrateKbps = (data["bitrateKbps"] as? Number)?.toInt() ?: 320,
            isDownloaded = isDownloaded,
            isFavorite = isFavorite,
            lyrics = data["lyrics"] as? String,
            playCount = (data["playCount"] as? Number)?.toLong() ?: 0L,
            releaseDateMs = releaseDateMs,
            genreIds = genreIds,
            genres = genres,
            artistIds = artistIds,
            artists = artists,
            credits = credits,
            ownerUid = (data["ownerUid"] as? String)?.trim()?.takeIf { it.isNotEmpty() }
        )
    }

    fun songToMap(song: Song): Map<String, Any?> = mapOf(
        "title" to song.title,
        "artist" to song.artist,
        "artistId" to song.artistId,
        "artistIds" to song.artistIds.ifEmpty { if (song.artistId.isNotBlank()) listOf(song.artistId) else emptyList() },
        "artists" to song.artists.ifEmpty { if (song.artist.isNotBlank()) listOf(song.artist) else emptyList() },
        "album" to song.album,
        "albumId" to song.albumId,
        "durationSec" to song.durationSec,
        "audioUrl" to song.audioUrl,
        "coverUrl" to song.coverUrl,
        "isLossless" to song.isLossless,
        "bitrateKbps" to song.bitrateKbps,
        "lyrics" to song.lyrics,
        "playCount" to song.playCount,
        "releaseDate" to song.releaseDateMs?.let { Timestamp(Date(it)) },
        "genreIds" to song.genreIds,
        "genres" to song.genres,
        "credits" to song.credits.map { credit ->
            buildMap {
                put("name", credit.name)
                put("role", credit.role)
                credit.artistId?.takeIf { it.isNotBlank() }?.let { put("artistId", it) }
            }
        },
        "ownerUid" to song.ownerUid
    )

    fun genreFromMap(id: String, data: Map<String, Any?>): Genre {
        val songIds = (data["songIds"] as? List<*>)?.filterIsInstance<String>().orEmpty()
        return Genre(
            id = id,
            name = data["name"] as? String ?: "Unknown Genre",
            description = data["description"] as? String ?: "",
            descriptionVi = data["descriptionVi"] as? String ?: "",
            coverUrl = data["coverUrl"] as? String ?: "",
            songIds = songIds
        )
    }

    fun artistFromMap(
        id: String,
        data: Map<String, Any?>,
        topSongs: List<Song> = emptyList(),
        albums: List<Album> = emptyList()
    ): Artist {
        return Artist(
            id = id,
            name = data["name"] as? String ?: "Unknown Artist",
            bio = data["bio"] as? String ?: "",
            bioVi = data["bioVi"] as? String ?: "",
            imageUrl = data["imageUrl"] as? String ?: "",
            monthlyListeners = data["monthlyListeners"] as? String ?: "0",
            isVerified = data["isVerified"] as? Boolean ?: false,
            isFollowed = data["isFollowed"] as? Boolean ?: false,
            topSongs = topSongs,
            albums = albums
        )
    }

    fun artistToMap(artist: Artist): Map<String, Any?> = mapOf(
        "name" to artist.name,
        "bio" to artist.bio,
        "imageUrl" to artist.imageUrl,
        "monthlyListeners" to artist.monthlyListeners,
        "isVerified" to artist.isVerified
    )

    fun albumFromMap(
        id: String,
        data: Map<String, Any?>,
        songs: List<Song> = emptyList()
    ): Album {
        return Album(
            id = id,
            title = data["title"] as? String ?: "Untitled Album",
            artist = data["artist"] as? String ?: "Various Artists",
            artistId = data["artistId"] as? String ?: "",
            coverUrl = data["coverUrl"] as? String ?: "",
            releaseYear = (data["releaseYear"] as? Number)?.toInt() ?: 2026,
            trackCount = (data["trackCount"] as? Number)?.toInt() ?: songs.size,
            durationSec = (data["durationSec"] as? Number)?.toInt() ?: songs.sumOf { it.durationSec },
            recordLabel = data["recordLabel"] as? String ?: "Melodia Records",
            songs = songs
        )
    }

    fun albumToMap(album: Album): Map<String, Any?> = mapOf(
        "title" to album.title,
        "artist" to album.artist,
        "artistId" to album.artistId,
        "coverUrl" to album.coverUrl,
        "releaseYear" to album.releaseYear,
        "trackCount" to album.trackCount,
        "durationSec" to album.durationSec,
        "recordLabel" to album.recordLabel
    )

    fun playlistFromMap(
        id: String,
        data: Map<String, Any?>,
        allSongs: Map<String, Song>
    ): Playlist {
        val rawSongIds = data["songIds"] as? List<*> ?: emptyList<Any?>()
        val resolvedSongs = rawSongIds.mapNotNull { entry ->
            val songId = entry as? String ?: return@mapNotNull null
            allSongs[songId]
        }
        return Playlist(
            id = id,
            name = data["name"] as? String ?: "Untitled Playlist",
            description = data["description"] as? String ?: "",
            descriptionVi = data["descriptionVi"] as? String ?: "",
            coverUrl = data["coverUrl"] as? String ?: "",
            creatorName = data["creatorName"] as? String ?: "You",
            isPublic = data["isPublic"] as? Boolean ?: true,
            isCollaborative = data["isCollaborative"] as? Boolean ?: false,
            isAutoSync = data["isAutoSync"] as? Boolean ?: true,
            songCount = resolvedSongs.size,
            durationSec = resolvedSongs.sumOf { it.durationSec },
            songs = resolvedSongs
        )
    }

    fun playlistToMap(
        name: String,
        description: String,
        coverUrl: String,
        creatorName: String,
        isPublic: Boolean,
        songIds: List<String>
    ): Map<String, Any?> = mapOf(
        "name" to name,
        "description" to description,
        "coverUrl" to coverUrl,
        "creatorName" to creatorName,
        "isPublic" to isPublic,
        "songIds" to songIds
    )
}
