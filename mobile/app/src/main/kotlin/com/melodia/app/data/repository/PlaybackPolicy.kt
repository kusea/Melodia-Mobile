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

    /**
     * Inserts [nextSong] immediately after [currentSongId] in [queue].
     * Leaves the queue unchanged if [nextSong] is already the active track, and removes any
     * prior occurrence elsewhere in [queue] before inserting at `activeIndex + 1`.
     */
    fun insertPlayNext(queue: List<Song>, currentSongId: String?, nextSong: Song): List<Song> {
        if (queue.isEmpty()) return listOf(nextSong)
        if (nextSong.id == currentSongId) return queue

        val withoutDuplicate = queue.filterNot { it.id == nextSong.id }.toMutableList()
        val activeIndex = currentSongId?.let { id -> withoutDuplicate.indexOfFirst { it.id == id } } ?: -1
        val insertIndex = if (activeIndex >= 0) activeIndex + 1 else 0
        withoutDuplicate.add(insertIndex, nextSong)
        return withoutDuplicate
    }

    data class QueueRemovalResult(
        val queue: List<Song>,
        val currentSongId: String?
    )

    /**
     * Removes the item at [index] when valid and resolves the next active track id if the
     * active song itself was removed.
     */
    fun removeFromQueue(
        queue: List<Song>,
        index: Int,
        currentSongId: String?
    ): QueueRemovalResult {
        if (index !in queue.indices) {
            return QueueRemovalResult(queue, currentSongId)
        }
        val removed = queue[index]
        val updated = queue.toMutableList().apply { removeAt(index) }
        val nextCurrentId = when {
            updated.isEmpty() -> null
            removed.id == currentSongId -> updated[index.coerceAtMost(updated.lastIndex)].id
            else -> currentSongId
        }
        return QueueRemovalResult(updated, nextCurrentId)
    }

    fun canSeekMediaItem(nextIndex: Int, queueSize: Int, mediaItemCount: Int): Boolean =
        nextIndex in 0 until queueSize && nextIndex < mediaItemCount

    enum class PlaybackErrorKind {
        NO_INTERNET,
        OFFLINE_MODE_ONLY,
        SOURCE_ERROR,
        UNKNOWN
    }

    fun classifyPlaybackError(
        isOnline: Boolean,
        isOfflineModeOnly: Boolean,
        isLocalEncrypted: Boolean,
        errorMessage: String?,
        causeClassNames: List<String> = emptyList(),
        isNetworkErrorCode: Boolean = false
    ): PlaybackErrorKind {
        if (!isLocalEncrypted && isOfflineModeOnly) {
            return PlaybackErrorKind.OFFLINE_MODE_ONLY
        }
        val lowerMsg = errorMessage?.lowercase().orEmpty()
        val hasNetworkCause = causeClassNames.any { name ->
            val lower = name.lowercase()
            lower.contains("unknownhost") ||
                lower.contains("connectexception") ||
                lower.contains("sockettimeout") ||
                lower.contains("noroutetohost") ||
                lower.contains("socketexception") ||
                lower.contains("httpdatasourceexception")
        }
        val hasNetworkText = lowerMsg.contains("unable to resolve host") ||
            lowerMsg.contains("failed to connect") ||
            lowerMsg.contains("network") ||
            lowerMsg.contains("timeout") ||
            lowerMsg.contains("offline") ||
            lowerMsg.contains("connection")

        if (!isLocalEncrypted && (!isOnline || isNetworkErrorCode || hasNetworkCause || hasNetworkText)) {
            return PlaybackErrorKind.NO_INTERNET
        }
        if (lowerMsg.contains("source error") || !isLocalEncrypted) {
            return PlaybackErrorKind.SOURCE_ERROR
        }
        return PlaybackErrorKind.UNKNOWN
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
