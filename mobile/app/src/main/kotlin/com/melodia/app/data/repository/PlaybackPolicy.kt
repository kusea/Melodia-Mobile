package com.melodia.app.data.repository

import com.melodia.app.domain.model.Song
import com.melodia.app.domain.repository.RepeatMode
import kotlin.random.Random

object PlaybackPolicy {

    const val GUEST_PREVIEW_LIMIT_MS = 30_000L
    const val QUALIFIED_PLAY_THRESHOLD_MS = 30_000L
    const val MAX_PROGRESS_TICK_DELTA_MS = 1_000L

    fun qualifiedPlayThresholdMs(durationMs: Long): Long {
        if (durationMs <= 0L || durationMs >= QUALIFIED_PLAY_THRESHOLD_MS) {
            return QUALIFIED_PLAY_THRESHOLD_MS
        }
        return (durationMs * 0.8).toLong().coerceAtLeast(1_000L)
    }

    fun shouldEnforceGuestPreviewLimit(
        isGuest: Boolean,
        positionMs: Long,
        isLocalEncrypted: Boolean = false
    ): Boolean = isGuest && !isLocalEncrypted && positionMs >= GUEST_PREVIEW_LIMIT_MS

    fun canResumePlayback(
        isGuest: Boolean,
        positionMs: Long,
        isLocalEncrypted: Boolean = false
    ): Boolean = !(isGuest && !isLocalEncrypted && positionMs >= GUEST_PREVIEW_LIMIT_MS)

    fun clampSeekPosition(
        isGuest: Boolean,
        requestedMs: Long,
        isLocalEncrypted: Boolean = false
    ): Long {
        val nonNegative = requestedMs.coerceAtLeast(0L)
        return if (isGuest && !isLocalEncrypted) nonNegative.coerceAtMost(GUEST_PREVIEW_LIMIT_MS) else nonNegative
    }

    fun nextRepeatMode(current: RepeatMode): RepeatMode = when (current) {
        RepeatMode.OFF -> RepeatMode.ALL
        RepeatMode.ALL -> RepeatMode.ONE
        RepeatMode.ONE -> RepeatMode.OFF
    }

    fun nextIndex(
        queueSize: Int,
        currentIndex: Int,
        repeatMode: RepeatMode
    ): Int? {
        if (queueSize <= 0) return null
        return when (repeatMode) {
            RepeatMode.ONE -> currentIndex.coerceIn(0, queueSize - 1)
            RepeatMode.ALL -> if (currentIndex in 0 until queueSize - 1) currentIndex + 1 else 0
            RepeatMode.OFF -> if (currentIndex in 0 until queueSize - 1) currentIndex + 1 else null
        }
    }

    fun shufflePreservingCurrent(
        queue: List<Song>,
        currentSongId: String?,
        random: Random = Random.Default
    ): List<Song> {
        if (queue.size <= 1) return queue
        if (currentSongId == null) return queue.shuffled(random)
        val currentIndex = queue.indexOfFirst { it.id == currentSongId }
        if (currentIndex < 0) return queue.shuffled(random)
        val current = queue[currentIndex]
        val remaining = queue.filterIndexed { index, _ -> index != currentIndex }.shuffled(random)
        return listOf(current) + remaining
    }

    fun retryDelayMsOrNull(attemptIndex: Int): Long? = when (attemptIndex) {
        0 -> 1_000L
        1 -> 2_000L
        else -> null
    }

    fun computeSleepTimerVolume(remainingSec: Int, smoothFadeOut: Boolean): Float {
        if (!smoothFadeOut) return 1.0f
        if (remainingSec > 30) return 1.0f
        if (remainingSec <= 0) return 0.0f
        return remainingSec / 30f
    }

    fun reorderQueue(queue: List<Song>, fromIndex: Int, toIndex: Int): List<Song> {
        if (fromIndex !in queue.indices || toIndex !in queue.indices || fromIndex == toIndex) {
            return queue
        }
        val mutable = queue.toMutableList()
        val item = mutable.removeAt(fromIndex)
        mutable.add(toIndex, item)
        return mutable
    }

    fun resolvePlaybackUri(song: Song, localEncryptedPath: String?): String {
        return if (!localEncryptedPath.isNullOrBlank()) {
            "melodia-enc://$localEncryptedPath"
        } else {
            song.audioUrl
        }
    }
}

/**
 * Tracks accumulated active playback duration per play session and triggers at most
 * one qualified play event once the 30s (or 80% for short tracks) threshold is reached.
 */
class QualifiedPlayTracker {
    private var activeSongId: String? = null
    private var accumulatedPlayMs: Long = 0L
    private var recordedForCurrentSession: Boolean = false

    fun startSession(songId: String) {
        activeSongId = songId
        accumulatedPlayMs = 0L
        recordedForCurrentSession = false
    }

    fun onPlaybackProgress(songId: String, deltaMs: Long, durationMs: Long): Boolean {
        if (activeSongId != songId) {
            startSession(songId)
        }
        if (recordedForCurrentSession) return false

        val safeDelta = deltaMs.coerceIn(0L, PlaybackPolicy.MAX_PROGRESS_TICK_DELTA_MS)
        accumulatedPlayMs += safeDelta

        val threshold = PlaybackPolicy.qualifiedPlayThresholdMs(durationMs)
        if (accumulatedPlayMs >= threshold) {
            recordedForCurrentSession = true
            return true
        }
        return false
    }

    fun currentAccumulatedMs(): Long = accumulatedPlayMs

    fun hasRecordedCurrentSession(): Boolean = recordedForCurrentSession
}
