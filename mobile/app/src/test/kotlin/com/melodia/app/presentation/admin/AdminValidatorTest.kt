package com.melodia.app.presentation.admin

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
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
}
