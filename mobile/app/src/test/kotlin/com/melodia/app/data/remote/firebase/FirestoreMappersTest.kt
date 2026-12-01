package com.melodia.app.data.remote.firebase

import com.melodia.app.domain.model.Album
import com.melodia.app.domain.model.GroupedSongCredit
import com.melodia.app.domain.model.Song
import com.melodia.app.domain.model.SongCredit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FirestoreMappersTest {

    @Test
    fun songFromMap_mapsFieldsAndLongNumbersCorrectly() {
        val data = mapOf<String, Any?>(
            "title" to "Midnight Echoes",
            "artist" to "Aurora Waves",
            "artistId" to "a_01",
            "album" to "Neon Odyssey",
            "albumId" to "al_01",
            "durationSec" to 222L,
            "audioUrl" to "https://res.cloudinary.com/demo/video/upload/midnight.mp3",
            "coverUrl" to "https://res.cloudinary.com/demo/image/upload/midnight.jpg",
            "isLossless" to false,
            "bitrateKbps" to 320L,
            "lyrics" to "[00:00.00]Line 1",
            "playCount" to 18419204L
        )

        val song = FirestoreMappers.songFromMap(
            id = "s_01",
            data = data,
            isFavorite = true,
            isDownloaded = true
        )

        assertEquals("s_01", song.id)
        assertEquals("Midnight Echoes", song.title)
        assertEquals("Aurora Waves", song.artist)
        assertEquals(222, song.durationSec)
        assertEquals(320, song.bitrateKbps)
        assertFalse(song.isLossless)
        assertTrue(song.isFavorite)
        assertTrue(song.isDownloaded)
        assertEquals("[00:00.00]Line 1", song.lyrics)
        assertEquals(18419204L, song.playCount)
    }

    @Test
    fun songFromMap_handlesMissingOptionalFieldsWithSensibleDefaults() {
        val data = mapOf<String, Any?>(
            "title" to "Minimal Track",
            "audioUrl" to "https://res.cloudinary.com/demo/video/upload/min.mp3"
        )

        val song = FirestoreMappers.songFromMap(
            id = "s_min",
            data = data,
            isFavorite = false,
            isDownloaded = false
        )

        assertEquals("s_min", song.id)
        assertEquals("Minimal Track", song.title)
        assertEquals("Unknown Artist", song.artist)
        assertEquals(0, song.durationSec)
        assertEquals(320, song.bitrateKbps)
        assertNull(song.lyrics)
        assertEquals(0L, song.playCount)
    }

    @Test
    fun artistAndAlbumFromMap_resolveNestedSongsAndAlbums() {
        val s1 = Song(
            id = "s_01",
            title = "Track 1",
            artist = "Aurora Waves",
            artistId = "a_01",
            album = "Neon Odyssey",
            albumId = "al_01",
            durationSec = 200,
            audioUrl = "https://res.cloudinary.com/demo/video/upload/t1.mp3",
            coverUrl = "https://res.cloudinary.com/demo/image/upload/t1.jpg"
        )

        val album = FirestoreMappers.albumFromMap(
            id = "al_01",
            data = mapOf(
                "title" to "Neon Odyssey",
                "artist" to "Aurora Waves",
                "artistId" to "a_01",
                "coverUrl" to "https://res.cloudinary.com/demo/image/upload/al.jpg",
                "releaseYear" to 2024L,
                "trackCount" to 1L,
                "durationSec" to 200L,
                "recordLabel" to "Melodia Records"
            ),
            songs = listOf(s1)
        )

        val artist = FirestoreMappers.artistFromMap(
            id = "a_01",
            data = mapOf(
                "name" to "Aurora Waves",
                "bio" to "Synthwave duo",
                "imageUrl" to "https://res.cloudinary.com/demo/image/upload/art.jpg",
                "monthlyListeners" to "1.2M",
                "isVerified" to true
            ),
            topSongs = listOf(s1),
            albums = listOf(album)
        )

        assertEquals(2024, album.releaseYear)
        assertEquals(1, album.songs.size)
        assertEquals("Aurora Waves", artist.name)
        assertEquals(1, artist.topSongs.size)
        assertEquals(1, artist.albums.size)
    }

    @Test
    fun playlistFromMap_resolvesKnownSongIdsAndIgnoresUnknownIds() {
        val s1 = Song(
            id = "s_01",
            title = "Track 1",
            artist = "Aurora Waves",
            artistId = "a_01",
            album = "Neon Odyssey",
            albumId = "al_01",
            durationSec = 180,
            audioUrl = "https://res.cloudinary.com/demo/video/upload/t1.mp3",
            coverUrl = "https://res.cloudinary.com/demo/image/upload/t1.jpg"
        )
        val s2 = s1.copy(id = "s_02", title = "Track 2", durationSec = 120)

        val playlist = FirestoreMappers.playlistFromMap(
            id = "pl_01",
            data = mapOf(
                "name" to "Late Night",
                "description" to "Drive mix",
                "coverUrl" to "https://res.cloudinary.com/demo/image/upload/pl.jpg",
                "creatorName" to "Linh",
                "isPublic" to false,
                "songIds" to listOf("s_01", "missing_song", "s_02")
            ),
            allSongs = mapOf("s_01" to s1, "s_02" to s2)
        )

        assertEquals("pl_01", playlist.id)
        assertEquals("Late Night", playlist.name)
        assertFalse(playlist.isPublic)
        assertEquals(2, playlist.songCount)
        assertEquals(300, playlist.durationSec)
        assertEquals(listOf("s_01", "s_02"), playlist.songs.map { it.id })
    }

    @Test
    fun songFromMapAndSongToMap_preserveOptionalReleaseDateTimestamp() {
        val releaseInstant = java.time.Instant.parse("2026-11-29T12:30:00Z")
        val timestamp = com.google.firebase.Timestamp(java.util.Date.from(releaseInstant))

        val song = FirestoreMappers.songFromMap(
            id = "s_rel",
            data = mapOf(
                "title" to "Release Track",
                "audioUrl" to "https://res.cloudinary.com/demo/video/upload/rel.mp3",
                "releaseDate" to timestamp
            )
        )

        assertEquals(releaseInstant.toEpochMilli(), song.releaseDateMs)

        val mappedBack = FirestoreMappers.songToMap(song)
        assertEquals(timestamp, mappedBack["releaseDate"])

        val withoutRelease = FirestoreMappers.songFromMap(
            id = "s_norel",
            data = mapOf("title" to "No Release", "audioUrl" to "https://example.com/a.mp3")
        )
        assertNull(withoutRelease.releaseDateMs)
        assertNull(FirestoreMappers.songToMap(withoutRelease)["releaseDate"])
    }

    @Test
    fun genreFromMapAndSongGenres_mapCorrectly() {
        val genre = FirestoreMappers.genreFromMap(
            id = "gen_1",
            data = mapOf(
                "name" to "Synthwave",
                "description" to "Retro electronic",
                "coverUrl" to "https://res.cloudinary.com/demo/image/upload/g1.jpg",
                "songIds" to listOf("s_01", "s_02")
            )
        )
        assertEquals("gen_1", genre.id)
        assertEquals("Synthwave", genre.name)
        assertEquals(listOf("s_01", "s_02"), genre.songIds)

        val song = FirestoreMappers.songFromMap(
            id = "s_01",
            data = mapOf(
                "title" to "Midnight Echoes",
                "audioUrl" to "https://res.cloudinary.com/demo/video/upload/s1.mp3",
                "genreIds" to listOf("gen_1"),
                "genres" to listOf("Synthwave")
            )
        )
        assertEquals(listOf("gen_1"), song.genreIds)
        assertEquals(listOf("Synthwave"), song.genres)
        assertEquals(listOf("gen_1"), FirestoreMappers.songToMap(song)["genreIds"])
        assertEquals(listOf("Synthwave"), FirestoreMappers.songToMap(song)["genres"])
    }

    @Test
    fun songFromMapAndSongToMap_mapMultiArtistIdsAndNames_andFallbackToSingleArtist() {
        val multi = FirestoreMappers.songFromMap(
            id = "s_collab",
            data = mapOf(
                "title" to "Duet Track",
                "artist" to "Aurora Waves, Synth Kid",
                "artistId" to "a_01",
                "artistIds" to listOf("a_01", "a_02"),
                "artists" to listOf("Aurora Waves", "Synth Kid"),
                "audioUrl" to "https://res.cloudinary.com/demo/video/upload/duet.mp3"
            )
        )
        assertEquals(listOf("a_01", "a_02"), multi.artistIds)
        assertEquals(listOf("Aurora Waves", "Synth Kid"), multi.artists)
        val multiMap = FirestoreMappers.songToMap(multi)
        assertEquals(listOf("a_01", "a_02"), multiMap["artistIds"])
        assertEquals(listOf("Aurora Waves", "Synth Kid"), multiMap["artists"])

        val legacy = FirestoreMappers.songFromMap(
            id = "s_legacy",
            data = mapOf(
                "title" to "Solo Track",
                "artist" to "Aurora Waves",
                "artistId" to "a_01",
                "audioUrl" to "https://res.cloudinary.com/demo/video/upload/solo.mp3"
            )
        )
        assertEquals(listOf("a_01"), legacy.artistIds)
        assertEquals(listOf("Aurora Waves"), legacy.artists)
    }

    @Test
    fun songFromMapAndSongToMap_mapCreditsWithOptionalArtistId() {
        val song = FirestoreMappers.songFromMap(
            id = "s_cred",
            data = mapOf(
                "title" to "Credited Track",
                "audioUrl" to "https://res.cloudinary.com/demo/video/upload/cred.mp3",
                "credits" to listOf(
                    mapOf("name" to "  Sơn Tùng M-TP ", "role" to " Composer ", "artistId" to "art_mtp"),
                    mapOf("name" to "Producer X", "role" to ""),
                    mapOf("name" to "   ", "role" to "Lyricist")
                )
            )
        )

        assertEquals(
            listOf(
                SongCredit(name = "Sơn Tùng M-TP", role = "Composer", artistId = "art_mtp"),
                SongCredit(name = "Producer X", role = "Contributor", artistId = null)
            ),
            song.credits
        )

        val mappedBack = FirestoreMappers.songToMap(song)["credits"] as List<*>
        assertEquals(2, mappedBack.size)
        assertEquals(
            mapOf("name" to "Sơn Tùng M-TP", "role" to "Composer", "artistId" to "art_mtp"),
            mappedBack[0]
        )
        assertEquals(
            mapOf("name" to "Producer X", "role" to "Contributor"),
            mappedBack[1]
        )
    }

    @Test
    fun songGroupedCredits_mergesMultipleRolesPerContributorPreservingOrderAndArtistId() {
        val song = Song(
            id = "s_multi_role",
            title = "COME MY WAY",
            artist = "Sơn Tùng M-TP, Tyga",
            artistId = "art_mtp",
            album = "Single",
            albumId = "alb_single",
            durationSec = 195,
            audioUrl = "https://res.cloudinary.com/demo/video/upload/cmw.mp3",
            coverUrl = "",
            credits = listOf(
                SongCredit(name = "Sơn Tùng M-TP", role = "Composer", artistId = null),
                SongCredit(name = "Long Halo", role = "Arranger", artistId = null),
                SongCredit(name = "sơn tùng m-tp", role = "Lyricist", artistId = "art_mtp"),
                SongCredit(name = "Sơn Tùng M-TP", role = "Composer", artistId = "art_mtp"),
                SongCredit(name = "Sơn Tùng M-TP", role = "Producer", artistId = null)
            )
        )

        assertEquals(
            listOf(
                GroupedSongCredit(
                    name = "Sơn Tùng M-TP",
                    roles = listOf("Composer", "Lyricist", "Producer"),
                    artistId = "art_mtp"
                ),
                GroupedSongCredit(
                    name = "Long Halo",
                    roles = listOf("Arranger"),
                    artistId = null
                )
            ),
            song.groupedCredits
        )
        assertEquals("Composer • Lyricist • Producer", song.groupedCredits[0].rolesFormatted)
    }

    @Test
    fun songFromMap_mapsOwnerUidAndPreservesNullWhenAbsent() {
        val owned = FirestoreMappers.songFromMap(
            id = "s_owned",
            data = mapOf(
                "title" to "Artist Track",
                "audioUrl" to "https://res.cloudinary.com/demo/video/upload/owned.mp3",
                "ownerUid" to "u_art_1"
            )
        )
        assertEquals("u_art_1", owned.ownerUid)
        assertEquals("u_art_1", FirestoreMappers.songToMap(owned)["ownerUid"])

        val unowned = FirestoreMappers.songFromMap(
            id = "s_unowned",
            data = mapOf(
                "title" to "Admin Track",
                "audioUrl" to "https://res.cloudinary.com/demo/video/upload/unowned.mp3"
            )
        )
        assertNull(unowned.ownerUid)
        assertNull(FirestoreMappers.songToMap(unowned)["ownerUid"])
    }
}
