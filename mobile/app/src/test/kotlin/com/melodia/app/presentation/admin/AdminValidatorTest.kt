package com.melodia.app.presentation.admin

import com.melodia.app.domain.model.Song
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AdminValidatorTest {

    @Test
    fun validateSongInput_returnsNull_whenAllFieldsValid() {
        val error = AdminCatalogValidator.validateSongInput(
            title = "Midnight City",
            artist = "Aurora Waves",
            durationSec = 210,
            audioUrl = "https://res.cloudinary.com/demo/video/upload/midnight.mp3",
            coverUrl = "https://res.cloudinary.com/demo/image/upload/midnight.jpg"
        )
        assertNull(error)
    }

    @Test
    fun validateSongInput_rejectsBlankTitleOrInvalidCloudinaryUrl() {
        val missingTitle = AdminCatalogValidator.validateSongInput(
            title = " ",
            artist = "Aurora Waves",
            durationSec = 200,
            audioUrl = "https://res.cloudinary.com/demo/video/upload/midnight.mp3",
            coverUrl = ""
        )
        assertEquals("Title is required", missingTitle)

        val badAudioUrl = AdminCatalogValidator.validateSongInput(
            title = "Song",
            artist = "Artist",
            durationSec = 200,
            audioUrl = "ftp://invalid.url/song.mp3",
            coverUrl = ""
        )
        assertEquals("Audio URL must start with http:// or https://", badAudioUrl)

        val badDuration = AdminCatalogValidator.validateSongInput(
            title = "Song",
            artist = "Artist",
            durationSec = 0,
            audioUrl = "https://res.cloudinary.com/demo/video/upload/midnight.mp3",
            coverUrl = ""
        )
        assertEquals("Duration must be greater than 0 seconds", badDuration)
    }

    @Test
    fun parseReleaseDateMillis_supportsBlankDateAndDateTime() {
        val zone = java.time.ZoneId.of("UTC")
        assertNull(AdminCatalogValidator.parseReleaseDateMillis("   ", zone).getOrThrow())

        val dateOnly = AdminCatalogValidator.parseReleaseDateMillis("2026-11-29", zone).getOrThrow()
        assertEquals(java.time.Instant.parse("2026-11-29T00:00:00Z").toEpochMilli(), dateOnly)

        val dateTime = AdminCatalogValidator.parseReleaseDateMillis("2026-11-29 19:30", zone).getOrThrow()
        assertEquals(java.time.Instant.parse("2026-11-29T19:30:00Z").toEpochMilli(), dateTime)

        val invalid = AdminCatalogValidator.parseReleaseDateMillis("29/11/2026", zone)
        assertEquals(true, invalid.isFailure)
    }

    @Test
    fun canArtistModifySong_allowsOwnedOrUnownedMatchingArtist_andBlocksAdminOwned() {
        val base = Song(
            id = "s1",
            title = "Track",
            artist = "Artist One",
            artistId = "a1",
            album = "Album",
            albumId = "alb1",
            durationSec = 180,
            audioUrl = "https://res.cloudinary.com/demo/video/upload/t.mp3",
            coverUrl = ""
        )

        assertTrue(
            ArtistStudioValidator.canArtistModifySong(
                song = base.copy(ownerUid = "u_art"),
                currentUid = "u_art",
                artistId = "a1"
            )
        )
        assertTrue(
            ArtistStudioValidator.canArtistModifySong(
                song = base.copy(ownerUid = null),
                currentUid = "u_art",
                artistId = "a1"
            )
        )
        assertFalse(
            ArtistStudioValidator.canArtistModifySong(
                song = base.copy(ownerUid = "u_admin"),
                currentUid = "u_art",
                artistId = "a1"
            )
        )
        assertFalse(
            ArtistStudioValidator.canArtistModifySong(
                song = base.copy(artistId = "a2", ownerUid = "u_art"),
                currentUid = "u_art",
                artistId = "a1"
            )
        )
    }

    @Test
    fun canDeleteAlbum_blocksWhenAnySongReferencesAlbumId_includingAdminOwnedSongs() {
        val adminOwnedSong = Song(
            id = "s_admin",
            title = "Admin Track",
            artist = "Artist One",
            artistId = "a1",
            album = "Debut",
            albumId = "alb1",
            durationSec = 200,
            audioUrl = "https://res.cloudinary.com/demo/video/upload/a.mp3",
            coverUrl = "",
            ownerUid = "u_admin"
        )
        val otherAlbumSong = adminOwnedSong.copy(id = "s_other", albumId = "alb2")

        assertFalse(ArtistStudioValidator.canDeleteAlbum("alb1", listOf(otherAlbumSong, adminOwnedSong)))
        assertTrue(ArtistStudioValidator.canDeleteAlbum("alb1", listOf(otherAlbumSong)))
        assertTrue(ArtistStudioValidator.canDeleteAlbum("alb1", emptyList()))
    }

    @Test
    fun filterCascadableSongs_excludesAdminOwnedTracksFromCascade() {
        val template = Song(
            id = "s1",
            title = "Track",
            artist = "Artist One",
            artistId = "a1",
            album = "Debut",
            albumId = "alb1",
            durationSec = 180,
            audioUrl = "https://res.cloudinary.com/demo/video/upload/t.mp3",
            coverUrl = ""
        )
        val owned = template.copy(id = "s_owned", ownerUid = "u_art")
        val unowned = template.copy(id = "s_unowned", ownerUid = null)
        val adminOwned = template.copy(id = "s_admin", ownerUid = "u_admin")
        val otherArtist = template.copy(id = "s_other", artistId = "a2", ownerUid = "u_art")

        val result = ArtistStudioValidator.filterCascadableSongs(
            songs = listOf(owned, unowned, adminOwned, otherArtist),
            artistId = "a1",
            currentUid = "u_art"
        )

        assertEquals(listOf("s_owned", "s_unowned"), result.map { it.id })
    }

    @Test
    fun validateAlbumInput_andValidateArtistProfileInput_rejectInvalidTitleYearAndUrls() {
        assertNull(
            ArtistStudioValidator.validateAlbumInput(
                title = "Neon Odyssey",
                releaseYear = 2026,
                coverUrl = "https://res.cloudinary.com/demo/image/upload/cover.jpg",
                recordLabel = "Melodia Records"
            )
        )
        assertNull(
            ArtistStudioValidator.validateAlbumInput(
                title = "Single",
                releaseYear = 1900,
                coverUrl = "",
                recordLabel = ""
            )
        )
        assertNotNull(
            ArtistStudioValidator.validateAlbumInput(
                title = "   ",
                releaseYear = 2026,
                coverUrl = "",
                recordLabel = "Melodia Records"
            )
        )
        assertNotNull(
            ArtistStudioValidator.validateAlbumInput(
                title = "Neon Odyssey",
                releaseYear = 1899,
                coverUrl = "",
                recordLabel = "Melodia Records"
            )
        )
        assertNotNull(
            ArtistStudioValidator.validateAlbumInput(
                title = "Neon Odyssey",
                releaseYear = 2101,
                coverUrl = "",
                recordLabel = "Melodia Records"
            )
        )
        assertNotNull(
            ArtistStudioValidator.validateAlbumInput(
                title = "Neon Odyssey",
                releaseYear = 2026,
                coverUrl = "ftp://example.com/cover.jpg",
                recordLabel = "Melodia Records"
            )
        )

        assertNull(
            ArtistStudioValidator.validateArtistProfileInput(
                name = "Aurora Waves",
                bio = "Electronic duo",
                imageUrl = "https://res.cloudinary.com/demo/image/upload/artist.jpg"
            )
        )
        assertNull(
            ArtistStudioValidator.validateArtistProfileInput(
                name = "Aurora Waves",
                bio = "",
                imageUrl = ""
            )
        )
        assertNotNull(
            ArtistStudioValidator.validateArtistProfileInput(
                name = " ",
                bio = "Bio",
                imageUrl = ""
            )
        )
        assertNotNull(
            ArtistStudioValidator.validateArtistProfileInput(
                name = "Aurora Waves",
                bio = "Bio",
                imageUrl = "file:///local/image.png"
            )
        )
    }

    @Test
    fun validateSongInput_enforcesFirestoreUpperBoundsForLyricsGenresAlbumAndAlbumId() {
        val validAudio = "https://res.cloudinary.com/demo/video/upload/midnight.mp3"
        val exact20kLyrics = "a".repeat(20_000)
        val over20kLyrics = "a".repeat(20_001)
        val exact20Genres = (1..20).map { "g$it" }
        val over20Genres = (1..21).map { "g$it" }
        val exact200Album = "A".repeat(200)
        val over200Album = "A".repeat(201)
        val exact100AlbumId = "alb_${"a".repeat(96)}"
        val over100AlbumId = "alb_${"a".repeat(97)}"

        assertNull(
            ArtistStudioValidator.validateSongInput(
                title = "Midnight City",
                artist = "Aurora Waves",
                durationSec = 210,
                audioUrl = validAudio,
                coverUrl = "",
                album = exact200Album,
                albumId = exact100AlbumId,
                lyrics = exact20kLyrics,
                genreIds = exact20Genres,
                genres = exact20Genres
            )
        )

        assertEquals(
            "Lyrics must be 20000 characters or fewer",
            ArtistStudioValidator.validateSongInput(
                title = "Midnight City",
                artist = "Aurora Waves",
                durationSec = 210,
                audioUrl = validAudio,
                coverUrl = "",
                lyrics = over20kLyrics
            )
        )

        assertEquals(
            "Select 20 genres or fewer",
            ArtistStudioValidator.validateSongInput(
                title = "Midnight City",
                artist = "Aurora Waves",
                durationSec = 210,
                audioUrl = validAudio,
                coverUrl = "",
                genreIds = over20Genres,
                genres = exact20Genres
            )
        )

        assertEquals(
            "Select 20 genres or fewer",
            ArtistStudioValidator.validateSongInput(
                title = "Midnight City",
                artist = "Aurora Waves",
                durationSec = 210,
                audioUrl = validAudio,
                coverUrl = "",
                genreIds = exact20Genres,
                genres = over20Genres
            )
        )

        assertEquals(
            "Album name must be 200 characters or fewer",
            ArtistStudioValidator.validateSongInput(
                title = "Midnight City",
                artist = "Aurora Waves",
                durationSec = 210,
                audioUrl = validAudio,
                coverUrl = "",
                album = over200Album
            )
        )

        assertEquals(
            "Album ID must be 100 characters or fewer",
            ArtistStudioValidator.validateSongInput(
                title = "Midnight City",
                artist = "Aurora Waves",
                durationSec = 210,
                audioUrl = validAudio,
                coverUrl = "",
                album = "Custom Album",
                albumId = over100AlbumId
            )
        )
    }

    @Test
    fun buildAlbumId_boundsLongCustomAlbumNamesTo100CharsAndPreservesUniqueness() {
        assertEquals("alb_single", ArtistStudioValidator.buildAlbumId(""))
        assertEquals("alb_single", ArtistStudioValidator.buildAlbumId("   Single   "))
        assertEquals("alb_neon_odyssey", ArtistStudioValidator.buildAlbumId("Neon Odyssey"))

        val exact96 = "a".repeat(96)
        assertEquals(100, ArtistStudioValidator.buildAlbumId(exact96).length)

        val name97 = "a".repeat(97)
        val id97 = ArtistStudioValidator.buildAlbumId(name97)
        assertTrue(id97.startsWith("alb_"))
        assertTrue(id97.length <= 100)
        assertEquals(id97, ArtistStudioValidator.buildAlbumId(name97))

        val longA = "Custom Long Album Title ".repeat(8) + "Part 1"
        val longB = "Custom Long Album Title ".repeat(8) + "Part 2"
        val idA = ArtistStudioValidator.buildAlbumId(longA)
        val idB = ArtistStudioValidator.buildAlbumId(longB)
        assertTrue(idA.length <= 100)
        assertTrue(idB.length <= 100)
        assertTrue(idA != idB)

        val nonAscii = "Đêm Nhạc Trữ Tình"
        val nonAsciiId = ArtistStudioValidator.buildAlbumId(nonAscii)
        assertTrue(nonAsciiId.startsWith("alb_"))
        assertTrue(nonAsciiId.length <= 100)
        val nonAsciiOnly = "夜空のメロディ"
        val nonAsciiOnlyId = ArtistStudioValidator.buildAlbumId(nonAsciiOnly)
        assertTrue(nonAsciiOnlyId.startsWith("alb_"))
        assertTrue(nonAsciiOnlyId.length <= 100)
        assertEquals(nonAsciiOnlyId, ArtistStudioValidator.buildAlbumId(nonAsciiOnly))
    }
}
