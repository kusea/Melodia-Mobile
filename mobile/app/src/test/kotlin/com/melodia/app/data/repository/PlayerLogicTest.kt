package com.melodia.app.data.repository

import com.melodia.app.domain.model.Song
import com.melodia.app.domain.repository.RepeatMode
import kotlin.random.Random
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
    fun repeatMode_cyclesOffAllOneOff() {
        assertEquals(RepeatMode.ALL, PlaybackPolicy.nextRepeatMode(RepeatMode.OFF))
        assertEquals(RepeatMode.ONE, PlaybackPolicy.nextRepeatMode(RepeatMode.ALL))
        assertEquals(RepeatMode.OFF, PlaybackPolicy.nextRepeatMode(RepeatMode.ONE))
    }

    @Test
    fun nextIndex_handlesRepeatOffAllAndOne() {
        assertEquals(1, PlaybackPolicy.nextIndex(queueSize = 3, currentIndex = 0, repeatMode = RepeatMode.OFF))
        assertEquals(null, PlaybackPolicy.nextIndex(queueSize = 3, currentIndex = 2, repeatMode = RepeatMode.OFF))
        assertEquals(0, PlaybackPolicy.nextIndex(queueSize = 3, currentIndex = 2, repeatMode = RepeatMode.ALL))
        assertEquals(1, PlaybackPolicy.nextIndex(queueSize = 3, currentIndex = 1, repeatMode = RepeatMode.ONE))
        assertEquals(2, PlaybackPolicy.nextIndex(queueSize = 3, currentIndex = 2, repeatMode = RepeatMode.ONE))
        assertEquals(null, PlaybackPolicy.nextIndex(queueSize = 0, currentIndex = 0, repeatMode = RepeatMode.ALL))
    }

    @Test
    fun shufflePreservingCurrent_keepsActiveSongFirst_andIncludesAllItems() {
        val queue = listOf(sampleSong("1"), sampleSong("2"), sampleSong("3"), sampleSong("4"))
        val shuffled = PlaybackPolicy.shufflePreservingCurrent(queue, currentSongId = "3", random = Random(42))

        assertEquals("3", shuffled.first().id)
        assertEquals(queue.map { it.id }.toSet(), shuffled.map { it.id }.toSet())
        assertEquals(queue.size, shuffled.size)

        // When currentSongId is null or not found, still preserves all items deterministically
        val shuffledNull = PlaybackPolicy.shufflePreservingCurrent(queue, currentSongId = null, random = Random(42))
        assertEquals(queue.map { it.id }.toSet(), shuffledNull.map { it.id }.toSet())
        assertEquals(queue.size, shuffledNull.size)
    }

    @Test
    fun guestPreviewLimit_exemptsLocalEncryptedFiles_andEnforcesOnRemoteStreams() {
        // Remote stream enforces 30s limit for guests
        assertTrue(PlaybackPolicy.shouldEnforceGuestPreviewLimit(isGuest = true, positionMs = 30_000L, isLocalEncrypted = false))
        assertFalse(PlaybackPolicy.canResumePlayback(isGuest = true, positionMs = 30_000L, isLocalEncrypted = false))
        assertEquals(30_000L, PlaybackPolicy.clampSeekPosition(isGuest = true, requestedMs = 95_000L, isLocalEncrypted = false))

        // Local encrypted download (.enc) is exempt from guest 30s limit
        assertFalse(PlaybackPolicy.shouldEnforceGuestPreviewLimit(isGuest = true, positionMs = 30_000L, isLocalEncrypted = true))
        assertFalse(PlaybackPolicy.shouldEnforceGuestPreviewLimit(isGuest = true, positionMs = 120_000L, isLocalEncrypted = true))
        assertTrue(PlaybackPolicy.canResumePlayback(isGuest = true, positionMs = 45_000L, isLocalEncrypted = true))
        assertEquals(95_000L, PlaybackPolicy.clampSeekPosition(isGuest = true, requestedMs = 95_000L, isLocalEncrypted = true))
    }

    @Test
    fun retryDelayMsOrNull_returns1sThen2sThenNull() {
        assertEquals(1000L, PlaybackPolicy.retryDelayMsOrNull(0))
        assertEquals(2000L, PlaybackPolicy.retryDelayMsOrNull(1))
        assertEquals(null, PlaybackPolicy.retryDelayMsOrNull(2))
        assertEquals(null, PlaybackPolicy.retryDelayMsOrNull(5))
    }

    @Test
    fun qualifiedPlayThresholdMs_uses30sDefaultAnd80PercentForShortTracks() {
        assertEquals(30_000L, PlaybackPolicy.qualifiedPlayThresholdMs(222_000L))
        assertEquals(30_000L, PlaybackPolicy.qualifiedPlayThresholdMs(30_000L))
        assertEquals(30_000L, PlaybackPolicy.qualifiedPlayThresholdMs(0L))
        assertEquals(16_000L, PlaybackPolicy.qualifiedPlayThresholdMs(20_000L))
        assertEquals(1_000L, PlaybackPolicy.qualifiedPlayThresholdMs(800L))
    }

    @Test
    fun qualifiedPlayTracker_triggersOnceAt30Seconds_andResetsOnNewSession() {
        val tracker = QualifiedPlayTracker()
        tracker.startSession("s_01")

        // 119 ticks * 250ms = 29,750ms -> not yet qualified
        repeat(119) {
            assertFalse(tracker.onPlaybackProgress("s_01", deltaMs = 250L, durationMs = 200_000L))
        }
        assertEquals(29_750L, tracker.currentAccumulatedMs())
        assertFalse(tracker.hasRecordedCurrentSession())

        // 120th tick reaches 30,000ms -> triggers once
        assertTrue(tracker.onPlaybackProgress("s_01", deltaMs = 250L, durationMs = 200_000L))
        assertTrue(tracker.hasRecordedCurrentSession())

        // Subsequent progress in the same session never triggers again
        repeat(20) {
            assertFalse(tracker.onPlaybackProgress("s_01", deltaMs = 250L, durationMs = 200_000L))
        }

        // Starting a new session (e.g. repeat or re-selecting song) allows another count after 30s
        tracker.startSession("s_01")
        assertFalse(tracker.hasRecordedCurrentSession())
        repeat(119) {
            assertFalse(tracker.onPlaybackProgress("s_01", deltaMs = 250L, durationMs = 200_000L))
        }
        assertTrue(tracker.onPlaybackProgress("s_01", deltaMs = 250L, durationMs = 200_000L))
    }

    @Test
    fun qualifiedPlayTracker_capsLargeDelta_soSeekOrSleepCannotFake30sInOneTick() {
        val tracker = QualifiedPlayTracker()
        tracker.startSession("s_01")

        // Even if wall clock jumped 60s in a single tick, delta is capped at MAX_PROGRESS_TICK_DELTA_MS (1000ms)
        assertFalse(tracker.onPlaybackProgress("s_01", deltaMs = 60_000L, durationMs = 180_000L))
        assertEquals(PlaybackPolicy.MAX_PROGRESS_TICK_DELTA_MS, tracker.currentAccumulatedMs())
    }

    @Test
    fun insertPlayNext_placesSongImmediatelyAfterActiveTrack_andHandlesDuplicateMove() {
        val s1 = sampleSong("s1")
        val s2 = sampleSong("s2")
        val s3 = sampleSong("s3")
        val s4 = sampleSong("s4")

        val afterInsert = PlaybackPolicy.insertPlayNext(
            queue = listOf(s1, s2, s3),
            currentSongId = "s1",
            nextSong = s4
        )
        assertEquals(listOf("s1", "s4", "s2", "s3"), afterInsert.map { it.id })

        val afterMove = PlaybackPolicy.insertPlayNext(
            queue = afterInsert,
            currentSongId = "s1",
            nextSong = s3
        )
        assertEquals(listOf("s1", "s3", "s4", "s2"), afterMove.map { it.id })

        val unchangedWhenActive = PlaybackPolicy.insertPlayNext(
            queue = afterMove,
            currentSongId = "s1",
            nextSong = s1
        )
        assertEquals(listOf("s1", "s3", "s4", "s2"), unchangedWhenActive.map { it.id })

        val movedEarlierToNext = PlaybackPolicy.insertPlayNext(
            queue = listOf(s1, s2, s3),
            currentSongId = "s2",
            nextSong = s1
        )
        assertEquals(listOf("s2", "s1", "s3"), movedEarlierToNext.map { it.id })

        val fromEmpty = PlaybackPolicy.insertPlayNext(
            queue = emptyList(),
            currentSongId = null,
            nextSong = s4
        )
        assertEquals(listOf("s4"), fromEmpty.map { it.id })
    }

    @Test
    fun removeFromQueue_andReorder_maintainValidIndicesOnEmptyOrSingleItem() {
        val s1 = sampleSong("s1")
        val s2 = sampleSong("s2")
        val s3 = sampleSong("s3")

        val emptyRemoved = PlaybackPolicy.removeFromQueue(emptyList(), index = 0, currentSongId = null)
        assertTrue(emptyRemoved.queue.isEmpty())
        assertEquals(null, emptyRemoved.currentSongId)
        assertTrue(PlaybackPolicy.reorderQueue(emptyList(), 0, 0).isEmpty())

        val single = listOf(s1)
        assertEquals(listOf("s1"), PlaybackPolicy.reorderQueue(single, 0, 0).map { it.id })
        assertEquals(listOf("s1"), PlaybackPolicy.reorderQueue(single, 0, 1).map { it.id })
        assertEquals(listOf("s1"), PlaybackPolicy.reorderQueue(single, -1, 0).map { it.id })

        val outOfBoundsSingle = PlaybackPolicy.removeFromQueue(single, index = 1, currentSongId = "s1")
        assertEquals(listOf("s1"), outOfBoundsSingle.queue.map { it.id })
        assertEquals("s1", outOfBoundsSingle.currentSongId)

        val removedSingle = PlaybackPolicy.removeFromQueue(single, index = 0, currentSongId = "s1")
        assertTrue(removedSingle.queue.isEmpty())
        assertEquals(null, removedSingle.currentSongId)

        val removedActiveFirst = PlaybackPolicy.removeFromQueue(
            queue = listOf(s1, s2, s3),
            index = 0,
            currentSongId = "s1"
        )
        assertEquals(listOf("s2", "s3"), removedActiveFirst.queue.map { it.id })
        assertEquals("s2", removedActiveFirst.currentSongId)

        val removedActiveLast = PlaybackPolicy.removeFromQueue(
            queue = listOf(s1, s2, s3),
            index = 2,
            currentSongId = "s3"
        )
        assertEquals(listOf("s1", "s2"), removedActiveLast.queue.map { it.id })
        assertEquals("s2", removedActiveLast.currentSongId)

        val removedNonActive = PlaybackPolicy.removeFromQueue(
            queue = listOf(s1, s2, s3),
            index = 0,
            currentSongId = "s2"
        )
        assertEquals(listOf("s2", "s3"), removedNonActive.queue.map { it.id })
        assertEquals("s2", removedNonActive.currentSongId)
    }

    @Test
    fun canSeekMediaItem_guardsQueueAndMediaItemCountBounds() {
        assertTrue(PlaybackPolicy.canSeekMediaItem(nextIndex = 1, queueSize = 3, mediaItemCount = 3))
        assertFalse(PlaybackPolicy.canSeekMediaItem(nextIndex = -1, queueSize = 3, mediaItemCount = 3))
        assertFalse(PlaybackPolicy.canSeekMediaItem(nextIndex = 3, queueSize = 3, mediaItemCount = 3))
        assertFalse(PlaybackPolicy.canSeekMediaItem(nextIndex = 2, queueSize = 3, mediaItemCount = 2))
        assertFalse(PlaybackPolicy.canSeekMediaItem(nextIndex = 0, queueSize = 0, mediaItemCount = 0))
    }

    @Test
    fun classifyPlaybackError_returnsOfflineModeOnly_whenOfflineModeEnabledAndNotLocal() {
        val kind = PlaybackPolicy.classifyPlaybackError(
            isOnline = true,
            isOfflineModeOnly = true,
            isLocalEncrypted = false,
            errorMessage = "Source error"
        )
        assertEquals(PlaybackPolicy.PlaybackErrorKind.OFFLINE_MODE_ONLY, kind)
    }

    @Test
    fun classifyPlaybackError_returnsNoInternet_whenDeviceOfflineOrNetworkCauseOrCode() {
        assertEquals(
            PlaybackPolicy.PlaybackErrorKind.NO_INTERNET,
            PlaybackPolicy.classifyPlaybackError(
                isOnline = false,
                isOfflineModeOnly = false,
                isLocalEncrypted = false,
                errorMessage = "Source error"
            )
        )
        assertEquals(
            PlaybackPolicy.PlaybackErrorKind.NO_INTERNET,
            PlaybackPolicy.classifyPlaybackError(
                isOnline = true,
                isOfflineModeOnly = false,
                isLocalEncrypted = false,
                errorMessage = "Source error",
                causeClassNames = listOf("java.net.UnknownHostException")
            )
        )
        assertEquals(
            PlaybackPolicy.PlaybackErrorKind.NO_INTERNET,
            PlaybackPolicy.classifyPlaybackError(
                isOnline = true,
                isOfflineModeOnly = false,
                isLocalEncrypted = false,
                errorMessage = "Source error",
                isNetworkErrorCode = true
            )
        )
    }

    @Test
    fun classifyPlaybackError_doesNotClassifyLocalEncryptedAsOfflineOrNoInternet() {
        assertEquals(
            PlaybackPolicy.PlaybackErrorKind.UNKNOWN,
            PlaybackPolicy.classifyPlaybackError(
                isOnline = false,
                isOfflineModeOnly = true,
                isLocalEncrypted = true,
                errorMessage = "Decoder failure"
            )
        )
        assertEquals(
            PlaybackPolicy.PlaybackErrorKind.SOURCE_ERROR,
            PlaybackPolicy.classifyPlaybackError(
                isOnline = false,
                isOfflineModeOnly = false,
                isLocalEncrypted = true,
                errorMessage = "Source error"
            )
        )
    }

    @Test
    fun classifyPlaybackError_returnsSourceError_whenOnlineWithoutNetworkCause() {
        assertEquals(
            PlaybackPolicy.PlaybackErrorKind.SOURCE_ERROR,
            PlaybackPolicy.classifyPlaybackError(
                isOnline = true,
                isOfflineModeOnly = false,
                isLocalEncrypted = false,
                errorMessage = "Source error"
            )
        )
    }
}
