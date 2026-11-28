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
}
