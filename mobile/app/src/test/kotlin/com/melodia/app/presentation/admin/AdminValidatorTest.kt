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
}
