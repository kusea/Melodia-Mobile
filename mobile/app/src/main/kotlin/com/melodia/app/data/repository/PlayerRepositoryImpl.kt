package com.melodia.app.data.repository

import android.content.ComponentName
import android.content.Context
import android.net.Uri
import android.os.SystemClock
import androidx.core.content.ContextCompat
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.melodia.app.domain.model.SleepTimerConfig
import com.melodia.app.domain.model.Song
import com.melodia.app.domain.repository.AuthRepository
import com.melodia.app.domain.repository.CatalogRepository
import com.melodia.app.domain.repository.PlayerRepository
import com.melodia.app.domain.repository.RepeatMode
import com.melodia.app.service.player.PlayerService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

class PlayerRepositoryImpl(
    private val context: Context,
    private val authRepository: AuthRepository,
    private val catalogRepository: CatalogRepository,
    private val resolveLocalEncryptedPath: (String) -> String? = { null },
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Main),
    private val elapsedRealtimeProvider: () -> Long = { SystemClock.elapsedRealtime() }
) : PlayerRepository {

    private var mediaController: MediaController? = null
    private var pendingPlayAction: (() -> Unit)? = null

    private val _currentSong = MutableStateFlow<Song?>(null)
    override val currentSong: StateFlow<Song?> = _currentSong.asStateFlow()

    private val _isPlaying = MutableStateFlow(false)
    override val isPlaying: StateFlow<Boolean> = _isPlaying.asStateFlow()

    private val _currentPositionMs = MutableStateFlow(0L)
    override val currentPositionMs: StateFlow<Long> = _currentPositionMs.asStateFlow()

    private val _durationMs = MutableStateFlow(0L)
    override val durationMs: StateFlow<Long> = _durationMs.asStateFlow()

    private val _isShuffleEnabled = MutableStateFlow(false)
    override val isShuffleEnabled: StateFlow<Boolean> = _isShuffleEnabled.asStateFlow()

    private val _repeatMode = MutableStateFlow(RepeatMode.OFF)
    override val repeatMode: StateFlow<RepeatMode> = _repeatMode.asStateFlow()

    private val _isBuffering = MutableStateFlow(false)
    override val isBuffering: StateFlow<Boolean> = _isBuffering.asStateFlow()

    private val _currentQueue = MutableStateFlow<List<Song>>(emptyList())
    override val currentQueue: StateFlow<List<Song>> = _currentQueue.asStateFlow()

    private val _sleepTimerConfig = MutableStateFlow(SleepTimerConfig())
    override val sleepTimerConfig: StateFlow<SleepTimerConfig> = _sleepTimerConfig.asStateFlow()

    private val _guestPreviewReached = MutableStateFlow(false)
    override val guestPreviewReached: StateFlow<Boolean> = _guestPreviewReached.asStateFlow()

    private val _playbackError = MutableStateFlow<String?>(null)
    override val playbackError: StateFlow<String?> = _playbackError.asStateFlow()

    private var originalQueue: List<Song> = emptyList()
    private var currentRetryCount: Int = 0
    private var retryJob: Job? = null
    private var progressTrackingJob: Job? = null
    private var sleepTimerJob: Job? = null
    private val qualifiedPlayTracker = QualifiedPlayTracker()

    init {
        connectController()
    }

    private fun connectController() {
        val sessionToken = SessionToken(context, ComponentName(context, PlayerService::class.java))
        val controllerFuture = MediaController.Builder(context, sessionToken).buildAsync()
        controllerFuture.addListener(
            {
                runCatching { controllerFuture.get() }.onSuccess { controller ->
                    mediaController = controller
                    controller.shuffleModeEnabled = false
                    controller.repeatMode = mapRepeatMode(_repeatMode.value)
                    controller.addListener(object : Player.Listener {
                        override fun onIsPlayingChanged(playing: Boolean) {
                            _isPlaying.value = playing
                            if (playing) startProgressTracking() else stopProgressTracking()
                        }

                        override fun onPlaybackStateChanged(playbackState: Int) {
                            _isBuffering.value = (playbackState == Player.STATE_BUFFERING)
                            if (playbackState == Player.STATE_READY) {
                                _durationMs.value = controller.duration.coerceAtLeast(0L)
                                currentRetryCount = 0
                            } else if (playbackState == Player.STATE_ENDED) {
                                _isPlaying.value = false
                            }
                        }

                        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                            val queue = _currentQueue.value
                            val transitionedSong = mediaItem?.mediaId?.let { id ->
                                queue.find { it.id == id }
                            } ?: queue.getOrNull(controller.currentMediaItemIndex)

                            if (transitionedSong != null) {
                                val shouldHandle = transitionedSong.id != _currentSong.value?.id ||
                                    reason == Player.MEDIA_ITEM_TRANSITION_REASON_REPEAT
                                if (shouldHandle) {
                                    retryJob?.cancel()
                                    retryJob = null
                                    currentRetryCount = 0
                                    _currentSong.value = transitionedSong
                                    _currentPositionMs.value = controller.currentPosition.coerceAtLeast(0L)
                                    _durationMs.value = controller.duration.coerceAtLeast(0L)
                                    _guestPreviewReached.value = false
                                    qualifiedPlayTracker.startSession(transitionedSong.id)

                                    scope.launch(Dispatchers.IO) {
                                        val user = authRepository.getCurrentUser().firstOrNull()
                                        if (user != null && !user.isGuest) {
                                            runCatching { catalogRepository.recordPlayHistory(transitionedSong.id) }
                                        }
                                    }

                                    scope.launch {
                                        val isGuest = authRepository.getCurrentUser().firstOrNull()?.isGuest ?: true
                                        val isLocalEncrypted = resolveLocalEncryptedPath(transitionedSong.id) != null
                                        if (PlaybackPolicy.shouldEnforceGuestPreviewLimit(
                                                isGuest = isGuest,
                                                positionMs = controller.currentPosition,
                                                isLocalEncrypted = isLocalEncrypted
                                            )
                                        ) {
                                            controller.pause()
                                            _isPlaying.value = false
                                            _guestPreviewReached.value = true
                                        }
                                    }
                                }
                            }
                        }

                        override fun onPlayerError(error: PlaybackException) {
                            _isPlaying.value = false
                            _isBuffering.value = false
                            val delayMs = PlaybackPolicy.retryDelayMsOrNull(currentRetryCount)
                            if (delayMs != null) {
                                currentRetryCount++
                                retryJob?.cancel()
                                retryJob = scope.launch {
                                    delay(delayMs)
                                    val activeController = mediaController ?: return@launch
                                    activeController.prepare()
                                    activeController.play()
                                }
                            } else {
                                retryJob?.cancel()
                                retryJob = null
                                currentRetryCount = 0
                                _playbackError.value =
                                    "Cannot play this song: ${error.localizedMessage ?: "Network or stream error"}"
                                val queue = _currentQueue.value
                                val nextIndex = controller.currentMediaItemIndex + 1
                                if (nextIndex in queue.indices) {
                                    controller.seekToDefaultPosition(nextIndex)
                                    controller.prepare()
                                    controller.play()
                                } else {
                                    controller.pause()
                                }
                            }
                        }
                    })
                    pendingPlayAction?.invoke()
                    pendingPlayAction = null
                }
            },
            ContextCompat.getMainExecutor(context)
        )
    }

    private fun startProgressTracking() {
        progressTrackingJob?.cancel()
        progressTrackingJob = scope.launch {
            var lastTickElapsedMs = elapsedRealtimeProvider()
            while (isActive) {
                val controller = mediaController ?: break
                if (!controller.isPlaying) break
                val nowElapsedMs = elapsedRealtimeProvider()
                val deltaMs = nowElapsedMs - lastTickElapsedMs
                lastTickElapsedMs = nowElapsedMs

                val pos = controller.currentPosition
                _currentPositionMs.value = pos
                _durationMs.value = controller.duration.coerceAtLeast(0L)

                val activeSong = _currentSong.value
                val isLocalEncrypted = activeSong?.let { resolveLocalEncryptedPath(it.id) != null } ?: false
                val currentUser = authRepository.getCurrentUser().firstOrNull()
                val isGuest = currentUser?.isGuest ?: true
                if (PlaybackPolicy.shouldEnforceGuestPreviewLimit(isGuest, pos, isLocalEncrypted)) {
                    controller.pause()
                    _isPlaying.value = false
                    _guestPreviewReached.value = true
                    break
                }

                val effectiveDurationMs = controller.duration.coerceAtLeast(
                    (activeSong?.durationSec ?: 0) * 1000L
                )
                if (!isGuest && activeSong != null &&
                    qualifiedPlayTracker.onPlaybackProgress(activeSong.id, deltaMs, effectiveDurationMs)
                ) {
                    scope.launch(Dispatchers.IO) {
                        runCatching { catalogRepository.recordQualifiedPlay(activeSong) }
                    }
                }
                delay(250)
            }
        }
    }

    private fun stopProgressTracking() {
        progressTrackingJob?.cancel()
        progressTrackingJob = null
    }

    override fun playSong(song: Song, queue: List<Song>) {
        retryJob?.cancel()
        retryJob = null
        currentRetryCount = 0

        val normalizedQueue = if (queue.any { it.id == song.id }) queue else listOf(song) + queue
        val isSameActiveQueue = normalizedQueue.isNotEmpty() &&
            normalizedQueue.map { it.id } == _currentQueue.value.map { it.id }
        val effectiveQueue = if (isSameActiveQueue) {
            _currentQueue.value
        } else {
            originalQueue = normalizedQueue
            if (_isShuffleEnabled.value) {
                PlaybackPolicy.shufflePreservingCurrent(normalizedQueue, song.id)
            } else {
                normalizedQueue
            }
        }

        _currentSong.value = song
        _currentQueue.value = effectiveQueue
        _currentPositionMs.value = 0L
        _guestPreviewReached.value = false
        _playbackError.value = null
        qualifiedPlayTracker.startSession(song.id)

        scope.launch(Dispatchers.IO) {
            val user = authRepository.getCurrentUser().firstOrNull()
            if (user != null && !user.isGuest) {
                runCatching { catalogRepository.recordPlayHistory(song.id) }
            }
        }

        val startPlayback: () -> Unit = {
            val controller = mediaController
            if (controller != null) {
                val startIndex = effectiveQueue.indexOfFirst { it.id == song.id }.coerceAtLeast(0)
                controller.shuffleModeEnabled = false
                controller.repeatMode = mapRepeatMode(_repeatMode.value)
                if (isSameActiveQueue && controller.mediaItemCount == effectiveQueue.size) {
                    controller.seekToDefaultPosition(startIndex)
                } else {
                    controller.setMediaItems(effectiveQueue.map(::buildMediaItem), startIndex, 0L)
                }
                controller.prepare()
                controller.play()
                _isPlaying.value = true
            }
        }

        if (mediaController != null) {
            startPlayback()
        } else {
            pendingPlayAction = startPlayback
        }
    }

    override fun dismissGuestPreviewNotice() {
        _guestPreviewReached.value = false
    }

    override fun dismissPlaybackError() {
        _playbackError.value = null
    }

    override fun togglePlayPause() {
        val controller = mediaController ?: return
        val activeSong = _currentSong.value
        if (controller.isPlaying) {
            controller.pause()
            _isPlaying.value = false
        } else if (activeSong != null) {
            scope.launch {
                val isGuest = authRepository.getCurrentUser().firstOrNull()?.isGuest ?: true
                val isLocalEncrypted = resolveLocalEncryptedPath(activeSong.id) != null
                if (!PlaybackPolicy.canResumePlayback(isGuest, controller.currentPosition, isLocalEncrypted)) {
                    _guestPreviewReached.value = true
                    _isPlaying.value = false
                } else {
                    controller.play()
                    _isPlaying.value = true
                }
            }
        }
    }

    override fun seekTo(positionMs: Long) {
        scope.launch {
            val isGuest = authRepository.getCurrentUser().firstOrNull()?.isGuest ?: true
            val isLocalEncrypted = _currentSong.value?.let { resolveLocalEncryptedPath(it.id) != null } ?: false
            val clamped = PlaybackPolicy.clampSeekPosition(isGuest, positionMs, isLocalEncrypted)
            mediaController?.seekTo(clamped)
            _currentPositionMs.value = clamped
            if (PlaybackPolicy.shouldEnforceGuestPreviewLimit(isGuest, positionMs, isLocalEncrypted)) {
                mediaController?.pause()
                _isPlaying.value = false
                _guestPreviewReached.value = true
            }
        }
    }

    override fun skipToNext() {
        val queue = _currentQueue.value
        val current = _currentSong.value ?: return
        val currentIndex = queue.indexOfFirst { it.id == current.id }
        val effectiveMode = if (_repeatMode.value == RepeatMode.ONE) RepeatMode.OFF else _repeatMode.value
        val targetIndex = PlaybackPolicy.nextIndex(
            queueSize = queue.size,
            currentIndex = currentIndex,
            repeatMode = effectiveMode
        )
        if (targetIndex != null) {
            val controller = mediaController
            if (controller != null && controller.mediaItemCount == queue.size) {
                controller.seekToDefaultPosition(targetIndex)
                controller.prepare()
                controller.play()
            } else {
                playSong(queue[targetIndex], queue)
            }
        } else {
            mediaController?.pause()
            _isPlaying.value = false
        }
    }

    override fun skipToPrevious() {
        val queue = _currentQueue.value
        val current = _currentSong.value ?: return
        val currentIndex = queue.indexOfFirst { it.id == current.id }
        if (currentIndex > 0) {
            val controller = mediaController
            if (controller != null && controller.mediaItemCount == queue.size) {
                controller.seekToDefaultPosition(currentIndex - 1)
                controller.prepare()
                controller.play()
            } else {
                playSong(queue[currentIndex - 1], queue)
            }
        } else {
            seekTo(0)
        }
    }

    override fun toggleShuffle() {
        val enableShuffle = !_isShuffleEnabled.value
        _isShuffleEnabled.value = enableShuffle
        if (enableShuffle) {
            originalQueue = _currentQueue.value
            val shuffled = PlaybackPolicy.shufflePreservingCurrent(originalQueue, _currentSong.value?.id)
            _currentQueue.value = shuffled
            syncQueuePreservingActiveItem(shuffled)
        } else {
            val restored = if (originalQueue.isNotEmpty()) originalQueue else _currentQueue.value
            _currentQueue.value = restored
            syncQueuePreservingActiveItem(restored)
        }
    }

    override fun toggleRepeat() {
        val next = PlaybackPolicy.nextRepeatMode(_repeatMode.value)
        _repeatMode.value = next
        mediaController?.repeatMode = mapRepeatMode(next)
    }

    override fun reorderQueue(fromIndex: Int, toIndex: Int) {
        val updated = PlaybackPolicy.reorderQueue(_currentQueue.value, fromIndex, toIndex)
        if (updated != _currentQueue.value) {
            _currentQueue.value = updated
            if (!_isShuffleEnabled.value) {
                originalQueue = updated
            }
            val controller = mediaController
            if (controller != null &&
                fromIndex in 0 until controller.mediaItemCount &&
                toIndex in 0 until controller.mediaItemCount
            ) {
                controller.moveMediaItem(fromIndex, toIndex)
            }
        }
    }

    override fun removeFromQueue(index: Int) {
        val list = _currentQueue.value.toMutableList()
        if (index in list.indices) {
            val removed = list.removeAt(index)
            _currentQueue.value = list
            originalQueue = originalQueue.filterNot { it.id == removed.id }
            val controller = mediaController
            if (controller != null && index in 0 until controller.mediaItemCount) {
                controller.removeMediaItem(index)
            }
            if (list.isEmpty()) {
                _currentSong.value = null
                _isPlaying.value = false
            }
        }
    }

    override fun clearQueue() {
        retryJob?.cancel()
        retryJob = null
        _currentQueue.value = emptyList()
        originalQueue = emptyList()
        _currentSong.value = null
        _isPlaying.value = false
        _isBuffering.value = false
        mediaController?.clearMediaItems()
    }

    private fun buildMediaItem(song: Song): MediaItem {
        val resolvedUri = PlaybackPolicy.resolvePlaybackUri(song, resolveLocalEncryptedPath(song.id))
        val metadata = MediaMetadata.Builder()
            .setTitle(song.title)
            .setArtist(song.artist)
            .setAlbumTitle(song.album)
            .apply {
                if (song.coverUrl.isNotBlank()) {
                    setArtworkUri(Uri.parse(song.coverUrl))
                }
            }
            .build()
        return MediaItem.Builder()
            .setMediaId(song.id)
            .setUri(resolvedUri)
            .setMediaMetadata(metadata)
            .build()
    }

    private fun mapRepeatMode(mode: RepeatMode): Int = when (mode) {
        RepeatMode.OFF -> Player.REPEAT_MODE_OFF
        RepeatMode.ALL -> Player.REPEAT_MODE_ALL
        RepeatMode.ONE -> Player.REPEAT_MODE_ONE
    }

    private fun syncQueuePreservingActiveItem(newQueue: List<Song>) {
        val controller = mediaController ?: return
        controller.shuffleModeEnabled = false
        if (newQueue.isEmpty()) {
            controller.clearMediaItems()
            return
        }
        val activeSongId = _currentSong.value?.id
        val currentControllerIndex = controller.currentMediaItemIndex
        val hasMatchingActiveItem = activeSongId != null &&
            currentControllerIndex in 0 until controller.mediaItemCount &&
            controller.getMediaItemAt(currentControllerIndex).mediaId == activeSongId
        val targetActiveIndex = if (activeSongId != null) {
            newQueue.indexOfFirst { it.id == activeSongId }
        } else {
            -1
        }

        if (hasMatchingActiveItem && targetActiveIndex >= 0) {
            if (currentControllerIndex + 1 < controller.mediaItemCount) {
                controller.removeMediaItems(currentControllerIndex + 1, controller.mediaItemCount)
            }
            if (currentControllerIndex > 0) {
                controller.removeMediaItems(0, currentControllerIndex)
            }
            val beforeItems = newQueue.subList(0, targetActiveIndex).map(::buildMediaItem)
            val afterItems = newQueue.subList(targetActiveIndex + 1, newQueue.size).map(::buildMediaItem)
            if (beforeItems.isNotEmpty()) {
                controller.addMediaItems(0, beforeItems)
            }
            if (afterItems.isNotEmpty()) {
                controller.addMediaItems(controller.mediaItemCount, afterItems)
            }
        } else {
            val startIndex = targetActiveIndex.coerceAtLeast(0)
            controller.setMediaItems(newQueue.map(::buildMediaItem), startIndex, 0L)
            controller.prepare()
        }
    }

    override fun setSleepTimer(minutes: Int, smoothFadeOut: Boolean) {
        cancelSleepTimer()
        if (minutes <= 0) return

        val totalSeconds = minutes * 60
        _sleepTimerConfig.value = SleepTimerConfig(
            durationMinutes = minutes,
            isSmoothFadeOut = smoothFadeOut,
            remainingSeconds = totalSeconds,
            isRunning = true
        )

        sleepTimerJob = scope.launch {
            var remaining = totalSeconds
            while (isActive && remaining > 0) {
                delay(1000)
                remaining--
                _sleepTimerConfig.value = _sleepTimerConfig.value.copy(remainingSeconds = remaining)
                mediaController?.volume = PlaybackPolicy.computeSleepTimerVolume(remaining, smoothFadeOut)
            }
            mediaController?.pause()
            mediaController?.volume = 1f
            _isPlaying.value = false
            _sleepTimerConfig.value = SleepTimerConfig(isRunning = false)
        }
    }

    override fun cancelSleepTimer() {
        sleepTimerJob?.cancel()
        sleepTimerJob = null
        mediaController?.volume = 1f
        _sleepTimerConfig.value = SleepTimerConfig(isRunning = false)
    }
}
