package com.melodia.app.data.repository

import com.melodia.app.domain.model.Song
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RecommendationEngineTest {

    private fun song(
        id: String,
        genres: List<String>,
        playCount: Long = 10L,
        releaseDateMs: Long? = null
    ) = Song(
        id = id,
        title = "Title $id",
        artist = "Artist $id",
        artistId = "a_$id",
        album = "Album",
        albumId = "al_1",
        durationSec = 200,
        audioUrl = "https://res.cloudinary.com/demo/video/upload/$id.mp3",
        coverUrl = "",
        playCount = playCount,
        releaseDateMs = releaseDateMs,
        genres = genres
    )

    @Test
    fun buildQuickPicks_prioritizesPreferredAndHistoryGenresOverPlayCount() {
        val popHit = song("s_pop", listOf("Pop"), playCount = 5000L)
        val synthSong = song("s_synth", listOf("Synthwave"), playCount = 100L)
        val ambientSong = song("s_amb", listOf("Ambient"), playCount = 200L)

        val picks = RecommendationEngine.buildQuickPicks(
            songs = listOf(popHit, synthSong, ambientSong),
            preferredGenres = listOf("Synthwave"),
            history = listOf(ambientSong)
        )

        assertEquals(listOf("s_synth", "s_amb", "s_pop"), picks.map { it.id })
    }

    @Test
    fun buildJumpBackIn_returnsListeningHistoryFirst_whenAvailable() {
        val s1 = song("s1", listOf("Pop"), playCount = 999L)
        val s2 = song("s2", listOf("Indie"), playCount = 10L)
        val s3 = song("s3", listOf("Synthwave"), playCount = 5L)

        val jumpBackIn = RecommendationEngine.buildJumpBackIn(
            songs = listOf(s1, s2, s3),
            preferredGenres = listOf("Pop"),
            history = listOf(s3, s2)
        )

        assertEquals(listOf("s3", "s2"), jumpBackIn.map { it.id })
    }

    @Test
    fun buildNewReleases_filtersAndSortsDescendingByReleaseDate() {
        val noDate = song("s_nodate", listOf("Pop"), releaseDateMs = null)
        val older = song("s_old", listOf("Pop"), releaseDateMs = 1_000_000L)
        val newer = song("s_new", listOf("Pop"), releaseDateMs = 2_000_000L)

        val releases = RecommendationEngine.buildNewReleases(listOf(noDate, older, newer))
        assertEquals(listOf("s_new", "s_old"), releases.map { it.id })
    }

    @Test
    fun buildSonicChemistry_returnsNullWithoutUserSignals_andBuildsRealMatchWhenSignalsExist() {
        val s1 = song("s1", listOf("Synthwave", "Ambient"))
        val s2 = song("s2", listOf("Pop"))

        assertNull(
            RecommendationEngine.buildSonicChemistry(
                songs = listOf(s1, s2),
                preferredGenres = emptyList(),
                history = emptyList()
            )
        )

        val match = RecommendationEngine.buildSonicChemistry(
            songs = listOf(s1, s2),
            preferredGenres = listOf("Synthwave"),
            history = listOf(s1)
        )
        assertNotNull(match)
        assertTrue(match!!.matchPercent in 65..99)
        assertEquals(listOf("s1"), match.tracks.map { it.id })
    }
}
