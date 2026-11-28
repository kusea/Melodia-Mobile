package com.melodia.app.data.repository

import com.melodia.app.domain.model.Song

object PlaybackPolicy {

    const val GUEST_PREVIEW_LIMIT_MS = 30_000L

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
