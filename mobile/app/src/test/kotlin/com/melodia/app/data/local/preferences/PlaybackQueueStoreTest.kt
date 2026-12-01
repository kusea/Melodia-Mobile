package com.melodia.app.data.local.preferences

import com.melodia.app.domain.model.Song
import com.melodia.app.domain.model.SongCredit
import com.melodia.app.domain.repository.RepeatMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class PlaybackQueueStoreTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private fun sampleSong(id: String): Song = Song(
        id = id,
        title = "Track $id",
        artist = "Artist $id",
        artistId = "artist_$id",
        album = "Album $id",
        albumId = "album_$id",
        durationSec = 215,
        audioUrl = "https://cdn.example.com/$id.flac",
        coverUrl = "https://cdn.example.com/$id.jpg",
        isLossless = true,
        bitrateKbps = 1411,
        isDownloaded = false,
        isFavorite = true,
        lyrics = "[00:05.00]Line $id",
        playCount = 42L,
        releaseDateMs = 1_700_000_000_000L,
        genreIds = listOf("g1"),
        genres = listOf("Electronic"),
        artistIds = listOf("artist_$id"),
        artists = listOf("Artist $id"),
        credits = listOf(SongCredit(name = "Producer $id", role = "Producer", artistId = "p_$id"))
    )

    @Test
    fun saveAndLoad_roundTripsQueueOriginalQueueRepeatAndShuffle() {
        val dir = tempFolder.newFolder("melodia_queue_store")
        val s1 = sampleSong("s1")
        val s2 = sampleSong("s2")
        val s3 = sampleSong("s3")

        val snapshot = PersistedPlaybackQueue(
            queue = listOf(s2, s3, s1).map(PersistedSong::fromSong),
            originalQueue = listOf(s1, s2, s3).map(PersistedSong::fromSong),
            currentSongId = "s2",
            isShuffleEnabled = true,
            repeatMode = RepeatMode.ALL
        )

        val store1 = PlaybackQueueStore(dir)
        store1.save(snapshot)

        val store2 = PlaybackQueueStore(dir)
        val loaded = store2.load()
        assertNotNull(loaded)
        loaded!!
        assertEquals(listOf("s2", "s3", "s1"), loaded.queue.map { it.id })
        assertEquals(listOf("s1", "s2", "s3"), loaded.originalQueue.map { it.id })
        assertEquals("s2", loaded.currentSongId)
        assertEquals(true, loaded.isShuffleEnabled)
        assertEquals(RepeatMode.ALL, loaded.repeatMode)
        assertEquals(s2, loaded.queue.first().toSong())

        store2.clear()
        val store3 = PlaybackQueueStore(dir)
        assertNull(store3.load())
        assertFalse(File(dir, "playback_queue.json").exists())
    }

    @Test
    fun load_returnsNullWhenCorruptedJsonOnDisk() {
        val dir = tempFolder.newFolder("melodia_queue_corrupt")
        File(dir, "playback_queue.json").writeText("{not valid json")
        val store = PlaybackQueueStore(dir)
        assertNull(store.load())
    }
}
