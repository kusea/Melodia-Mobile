package com.melodia.app.presentation.search

import com.melodia.app.domain.model.Genre
import com.melodia.app.domain.model.Song
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SearchFilterTest {

    @Test
    fun filterSongsByGenre_matchesByGenreIdGenreSongIdsAndGenreName() {
        val synth = Genre(id = "gen_synth", name = "Synthwave", songIds = listOf("s_2"))
        val pop = Genre(id = "gen_pop", name = "Pop")

        val s1 = Song("s_1", "Track 1", "A", "a1", "Alb", "al1", 180, "https://a.mp3", "", genreIds = listOf("gen_synth"))
        val s2 = Song("s_2", "Track 2", "B", "a2", "Alb", "al1", 190, "https://b.mp3", "")
        val s3 = Song("s_3", "Track 3", "C", "a3", "Alb", "al1", 200, "https://c.mp3", "", genres = listOf("Pop"))

        val songs = listOf(s1, s2, s3)

        assertEquals(listOf("s_1", "s_2", "s_3"), filterSongsByGenre(songs, null).map { it.id })
        assertEquals(listOf("s_1", "s_2"), filterSongsByGenre(songs, synth).map { it.id })
        assertEquals(listOf("s_3"), filterSongsByGenre(songs, pop).map { it.id })
    }

    @Test
    fun normalizeRecentSearchTerm_trimsAndRejectsBlankOrSingleChar() {
        assertNull(normalizeRecentSearchTerm("   "))
        assertNull(normalizeRecentSearchTerm("a"))
        assertEquals("Midnight", normalizeRecentSearchTerm("  Midnight  "))
        assertEquals(100, normalizeRecentSearchTerm("x".repeat(150))?.length)
    }

    @Test
    fun filterOfflinePlayableSongs_returnsOnlyDownloadedWhenDownloadsOnlyTrue_andAllWhenFalse() {
        val downloaded = Song(
            id = "s_dl",
            title = "Cached Track",
            artist = "A",
            artistId = "a1",
            album = "Alb",
            albumId = "al1",
            durationSec = 180,
            audioUrl = "https://a.mp3",
            coverUrl = "",
            isDownloaded = true
        )
        val remoteOnly = Song(
            id = "s_remote",
            title = "Streaming Track",
            artist = "B",
            artistId = "a2",
            album = "Alb",
            albumId = "al1",
            durationSec = 200,
            audioUrl = "https://b.mp3",
            coverUrl = "",
            isDownloaded = false
        )

        val songs = listOf(downloaded, remoteOnly)

        assertEquals(listOf("s_dl"), filterOfflinePlayableSongs(songs, downloadsOnly = true).map { it.id })
        assertEquals(listOf("s_dl", "s_remote"), filterOfflinePlayableSongs(songs, downloadsOnly = false).map { it.id })
    }
}
