package com.melodia.app.data.repository

import com.melodia.app.domain.model.Song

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

    fun shouldEnforceGuestPreviewLimit(isGuest: Boolean, positionMs: Long): Boolean =
        isGuest && positionMs >= GUEST_PREVIEW_LIMIT_MS

    fun canResumePlayback(isGuest: Boolean, positionMs: Long): Boolean =
        !(isGuest && positionMs >= GUEST_PREVIEW_LIMIT_MS)

    fun clampSeekPosition(isGuest: Boolean, requestedMs: Long): Long {
        val nonNegative = requestedMs.coerceAtLeast(0L)
        return if (isGuest) nonNegative.coerceAtMost(GUEST_PREVIEW_LIMIT_MS) else nonNegative
    }

    fun nextIndex(
        queueSize: Int,
        currentIndex: Int,
        isShuffle: Boolean,
        isRepeat: Boolean,
        randomPick: Int = if (queueSize > 0) (0 until queueSize).random() else 0
    ): Int? {
        if (queueSize <= 0) return null
        if (isShuffle) {
            if (queueSize == 1) return 0
            return if (randomPick != currentIndex) randomPick else (currentIndex + 1) % queueSize
        }
        if (currentIndex in 0 until queueSize - 1) {
            return currentIndex + 1
        }
        return if (isRepeat) 0 else null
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
