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

    private val _isRepeatEnabled = MutableStateFlow(false)
    override val isRepeatEnabled: StateFlow<Boolean> = _isRepeatEnabled.asStateFlow()

    private val _currentQueue = MutableStateFlow<List<Song>>(emptyList())
    override val currentQueue: StateFlow<List<Song>> = _currentQueue.asStateFlow()

    private val _sleepTimerConfig = MutableStateFlow(SleepTimerConfig())
    override val sleepTimerConfig: StateFlow<SleepTimerConfig> = _sleepTimerConfig.asStateFlow()

    private val _guestPreviewReached = MutableStateFlow(false)
    override val guestPreviewReached: StateFlow<Boolean> = _guestPreviewReached.asStateFlow()

    private val _playbackError = MutableStateFlow<String?>(null)
    override val playbackError: StateFlow<String?> = _playbackError.asStateFlow()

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
                    controller.addListener(object : Player.Listener {
                        override fun onIsPlayingChanged(playing: Boolean) {
                            _isPlaying.value = playing
                            if (playing) startProgressTracking() else stopProgressTracking()
                        }

                        override fun onPlaybackStateChanged(playbackState: Int) {
                            if (playbackState == Player.STATE_READY) {
                                _durationMs.value = controller.duration.coerceAtLeast(0L)
                            } else if (playbackState == Player.STATE_ENDED) {
                                if (_isRepeatEnabled.value) {
                                    _currentSong.value?.let { qualifiedPlayTracker.startSession(it.id) }
                                    controller.seekTo(0)
                                    controller.play()
                                } else {
                                    skipToNext()
                                }
                            }
                        }

                        override fun onPlayerError(error: PlaybackException) {
                            _isPlaying.value = false
                            _playbackError.value = "Cannot play this song: ${error.localizedMessage ?: "Network or stream error"}"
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

                val currentUser = authRepository.getCurrentUser().firstOrNull()
                val isGuest = currentUser?.isGuest ?: true
                if (PlaybackPolicy.shouldEnforceGuestPreviewLimit(isGuest, pos)) {
                    controller.pause()
                    _isPlaying.value = false
                    _guestPreviewReached.value = true
                    break
                }

                val activeSong = _currentSong.value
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
        _currentSong.value = song
        _currentQueue.value = if (queue.any { it.id == song.id }) queue else listOf(song) + queue
        _guestPreviewReached.value = false
        _playbackError.value = null
        qualifiedPlayTracker.startSession(song.id)

        scope.launch(Dispatchers.IO) {
            runCatching { catalogRepository.recordPlayHistory(song.id) }
        }

        val startPlayback: () -> Unit = {
            val controller = mediaController
            if (controller != null) {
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
                val mediaItem = MediaItem.Builder()
                    .setMediaId(song.id)
                    .setUri(resolvedUri)
                    .setMediaMetadata(metadata)
                    .build()
                controller.setMediaItem(mediaItem)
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
        if (controller.isPlaying) {
            controller.pause()
            _isPlaying.value = false
        } else if (_currentSong.value != null) {
            scope.launch {
                val isGuest = authRepository.getCurrentUser().firstOrNull()?.isGuest ?: true
                if (!PlaybackPolicy.canResumePlayback(isGuest, controller.currentPosition)) {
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
            val clamped = PlaybackPolicy.clampSeekPosition(isGuest, positionMs)
            mediaController?.seekTo(clamped)
            _currentPositionMs.value = clamped
            if (isGuest && positionMs >= PlaybackPolicy.GUEST_PREVIEW_LIMIT_MS) {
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
        val targetIndex = PlaybackPolicy.nextIndex(
            queueSize = queue.size,
            currentIndex = currentIndex,
            isShuffle = _isShuffleEnabled.value,
            isRepeat = _isRepeatEnabled.value
        )
        if (targetIndex != null) {
            playSong(queue[targetIndex], queue)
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
            playSong(queue[currentIndex - 1], queue)
        } else {
            seekTo(0)
        }
    }

    override fun toggleShuffle() {
        _isShuffleEnabled.value = !_isShuffleEnabled.value
    }

    override fun toggleRepeat() {
        _isRepeatEnabled.value = !_isRepeatEnabled.value
    }

    override fun reorderQueue(fromIndex: Int, toIndex: Int) {
        _currentQueue.value = PlaybackPolicy.reorderQueue(_currentQueue.value, fromIndex, toIndex)
    }

    override fun removeFromQueue(index: Int) {
        val list = _currentQueue.value.toMutableList()
        if (index in list.indices) {
            list.removeAt(index)
            _currentQueue.value = list
        }
    }

    override fun clearQueue() {
        _currentQueue.value = emptyList()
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
