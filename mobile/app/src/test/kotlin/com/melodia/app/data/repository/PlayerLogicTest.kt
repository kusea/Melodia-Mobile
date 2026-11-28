package com.melodia.app.data.repository

import com.melodia.app.domain.model.Song
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PlayerLogicTest {

    private fun sampleSong(id: String, remoteUrl: String = "https://res.cloudinary.com/demo/video/upload/$id.mp3") =
        Song(
            id = id,
            title = "Song $id",
            artist = "Artist",
            artistId = "a1",
            album = "Album",
            albumId = "al1",
            durationSec = 200,
            audioUrl = remoteUrl,
            coverUrl = ""
        )

    @Test
    fun guestPreviewLimit_triggersAt30000Ms_forGuestOnly() {
        assertFalse(PlaybackPolicy.shouldEnforceGuestPreviewLimit(isGuest = true, positionMs = 29_999L))
        assertTrue(PlaybackPolicy.shouldEnforceGuestPreviewLimit(isGuest = true, positionMs = 30_000L))
        assertTrue(PlaybackPolicy.shouldEnforceGuestPreviewLimit(isGuest = true, positionMs = 45_000L))
    }

    @Test
    fun guestPreviewLimit_doesNotTrigger_forRegisteredUser() {
        assertFalse(PlaybackPolicy.shouldEnforceGuestPreviewLimit(isGuest = false, positionMs = 30_000L))
        assertFalse(PlaybackPolicy.shouldEnforceGuestPreviewLimit(isGuest = false, positionMs = 120_000L))
    }

    @Test
    fun sleepTimerFadeVolume_rampsLinearlyFrom1To0_inFinal30Seconds() {
        assertEquals(1.0f, PlaybackPolicy.computeSleepTimerVolume(remainingSec = 45, smoothFadeOut = true), 0.001f)
        assertEquals(1.0f, PlaybackPolicy.computeSleepTimerVolume(remainingSec = 30, smoothFadeOut = true), 0.001f)
        assertEquals(0.5f, PlaybackPolicy.computeSleepTimerVolume(remainingSec = 15, smoothFadeOut = true), 0.001f)
        assertEquals(0.0f, PlaybackPolicy.computeSleepTimerVolume(remainingSec = 0, smoothFadeOut = true), 0.001f)
        assertEquals(1.0f, PlaybackPolicy.computeSleepTimerVolume(remainingSec = 10, smoothFadeOut = false), 0.001f)
    }

    @Test
    fun reorderQueue_movesItemCorrectly_andIgnoresOutOfBounds() {
        val initial = listOf(sampleSong("1"), sampleSong("2"), sampleSong("3"))
        val reordered = PlaybackPolicy.reorderQueue(initial, fromIndex = 0, toIndex = 2)
        assertEquals(listOf("2", "3", "1"), reordered.map { it.id })

        val unchanged = PlaybackPolicy.reorderQueue(initial, fromIndex = -1, toIndex = 2)
        assertEquals(listOf("1", "2", "3"), unchanged.map { it.id })
    }

    @Test
    fun resolvePlaybackUri_prefersLocalEncryptedUri_whenDownloadedFileExists() {
        val song = sampleSong("s_01", "https://res.cloudinary.com/demo/video/upload/s_01.mp3")
        val uriLocal = PlaybackPolicy.resolvePlaybackUri(song, localEncryptedPath = "/data/user/0/com.melodia.app/files/downloads/s_01.enc")
        assertEquals("melodia-enc:///data/user/0/com.melodia.app/files/downloads/s_01.enc", uriLocal)

        val uriRemote = PlaybackPolicy.resolvePlaybackUri(song, localEncryptedPath = null)
        assertEquals("https://res.cloudinary.com/demo/video/upload/s_01.mp3", uriRemote)
    }

    @Test
    fun clampSeekPosition_restrictsGuestPast30Seconds() {
        assertEquals(15_000L, PlaybackPolicy.clampSeekPosition(isGuest = true, requestedMs = 15_000L))
        assertEquals(30_000L, PlaybackPolicy.clampSeekPosition(isGuest = true, requestedMs = 95_000L))
        assertEquals(95_000L, PlaybackPolicy.clampSeekPosition(isGuest = false, requestedMs = 95_000L))
    }

    @Test
    fun canResumePlayback_blocksGuestAtOrPast30Seconds() {
        assertTrue(PlaybackPolicy.canResumePlayback(isGuest = true, positionMs = 20_000L))
        assertFalse(PlaybackPolicy.canResumePlayback(isGuest = true, positionMs = 30_000L))
        assertTrue(PlaybackPolicy.canResumePlayback(isGuest = false, positionMs = 30_000L))
    }

    @Test
    fun nextIndex_checksShuffleBeforeSequentialAndStopsAtEndWhenRepeatOff() {
        // Sequential advances cleanly and returns null at the end when repeat & shuffle are off
        assertEquals(1, PlaybackPolicy.nextIndex(queueSize = 3, currentIndex = 0, isShuffle = false, isRepeat = false, randomPick = 2))
        assertEquals(null, PlaybackPolicy.nextIndex(queueSize = 3, currentIndex = 2, isShuffle = false, isRepeat = false, randomPick = 0))
        // Repeat wraps from last back to 0
        assertEquals(0, PlaybackPolicy.nextIndex(queueSize = 3, currentIndex = 2, isShuffle = false, isRepeat = true, randomPick = 0))
        // Shuffle picks another index even when not at end of queue
        assertEquals(2, PlaybackPolicy.nextIndex(queueSize = 3, currentIndex = 0, isShuffle = true, isRepeat = false, randomPick = 2))
    }
}
