package com.melodia.app.presentation.player

import android.content.Context
import android.media.AudioDeviceInfo
import android.media.AudioManager
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.PlaylistAdd
import androidx.compose.material.icons.automirrored.filled.QueueMusic
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Repeat
import androidx.compose.material.icons.filled.RepeatOne
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.melodia.app.R
import com.melodia.app.domain.model.GroupedSongCredit
import com.melodia.app.domain.model.Song
import com.melodia.app.domain.repository.RepeatMode
import com.melodia.app.presentation.common.LanguageTogglePill
import com.melodia.app.presentation.common.ResponsiveLayoutPolicy
import com.melodia.app.presentation.theme.CyanAccent
import com.melodia.app.presentation.theme.HiResGold
import com.melodia.app.presentation.theme.MelodiaTheme
import com.melodia.app.presentation.theme.NeonViolet

@Composable
fun NowPlayingScreen(
    song: Song?,
    isPlaying: Boolean,
    isBuffering: Boolean = false,
    currentPositionMs: Long,
    durationMs: Long,
    isShuffle: Boolean,
    repeatMode: RepeatMode,
    onClose: () -> Unit,
    onTogglePlayPause: () -> Unit,
    onSeekTo: (Long) -> Unit,
    onSkipNext: () -> Unit,
    onSkipPrevious: () -> Unit,
    onToggleShuffle: () -> Unit,
    onToggleRepeat: () -> Unit,
    onToggleFavorite: (String) -> Unit,
    onOpenQueue: () -> Unit,
    onOpenSleepTimer: () -> Unit,
    onOpenLyrics: () -> Unit,
    onOpenCredits: () -> Unit = {},
    onArtistClick: (String) -> Unit = {},
    onAddToPlaylist: () -> Unit = {},
    onOpenMoreOptions: () -> Unit = {},
    playingContextLabel: String = "",
    modifier: Modifier = Modifier
) {
    if (song == null) return

    var isSeeking by remember { mutableStateOf(false) }
    var seekPositionMs by remember { mutableStateOf(0f) }

    val displayPosition = if (isSeeking) seekPositionMs.toLong() else currentPositionMs
    val totalDuration = (if (durationMs > 0) durationMs else (song.durationSec * 1000L)).coerceAtLeast(1L)
    val parsedLyrics = remember(song.lyrics) { parseLyrics(song.lyrics ?: "") }
    val lyricsPreview = remember(parsedLyrics, displayPosition) {
        buildLyricsPreview(parsedLyrics, displayPosition)
    }
    val groupedCredits = remember(song.credits) { song.groupedCredits }

    val currentSeconds = (displayPosition / 1000).toInt()
    val remainingSeconds = ((totalDuration - displayPosition) / 1000).toInt().coerceAtLeast(0)
    val currentFormatted = "%d:%02d".format(currentSeconds / 60, currentSeconds % 60)
    val remainingFormatted = "-%d:%02d".format(remainingSeconds / 60, remainingSeconds % 60)

    Surface(
        modifier = modifier.fillMaxSize(),
        color = MaterialTheme.colorScheme.background
    ) {
        BoxWithConstraints(
            modifier = Modifier.fillMaxSize(),
            contentAlignment = Alignment.TopCenter
        ) {
            val widthDp = maxWidth.value.toInt()
            val heightDp = maxHeight.value.toInt()
            val twoPane = ResponsiveLayoutPolicy.isTwoPanePlayer(widthDp, heightDp)

            if (twoPane) {
                val artSize = ResponsiveLayoutPolicy.twoPaneArtworkMaxDp(widthDp, heightDp).dp
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .widthIn(max = 980.dp)
                        .padding(horizontal = 24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Spacer(modifier = Modifier.height(10.dp))
                    NowPlayingTopBar(
                        song = song,
                        playingContextLabel = playingContextLabel,
                        onClose = onClose,
                        onOpenSleepTimer = onOpenSleepTimer
                    )
                    Spacer(modifier = Modifier.height(12.dp))
                    Row(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(28.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(
                            modifier = Modifier
                                .weight(0.44f)
                                .fillMaxHeight(),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center
                        ) {
                            NowPlayingArtwork(
                                coverUrl = song.coverUrl,
                                title = song.title,
                                isBuffering = isBuffering,
                                artworkSize = artSize
                            )
                            if (song.isLossless) {
                                Spacer(modifier = Modifier.height(12.dp))
                                NowPlayingLosslessBadge()
                            }
                        }

                        Column(
                            modifier = Modifier
                                .weight(0.56f)
                                .fillMaxHeight()
                                .verticalScroll(rememberScrollState()),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            NowPlayingTrackHeader(
                                song = song,
                                onArtistClick = onArtistClick,
                                onToggleFavorite = onToggleFavorite,
                                onAddToPlaylist = onAddToPlaylist,
                                onOpenMoreOptions = onOpenMoreOptions
                            )
                            Spacer(modifier = Modifier.height(12.dp))
                            NowPlayingTransportSection(
                                sliderValue = if (isSeeking) seekPositionMs else displayPosition.toFloat(),
                                totalDuration = totalDuration.toFloat(),
                                currentFormatted = currentFormatted,
                                remainingFormatted = remainingFormatted,
                                isPlaying = isPlaying,
                                isShuffle = isShuffle,
                                repeatMode = repeatMode,
                                onSeekChange = {
                                    isSeeking = true
                                    seekPositionMs = it
                                },
                                onSeekFinished = {
                                    isSeeking = false
                                    onSeekTo(seekPositionMs.toLong())
                                },
                                onToggleShuffle = onToggleShuffle,
                                onSkipPrevious = onSkipPrevious,
                                onTogglePlayPause = onTogglePlayPause,
                                onSkipNext = onSkipNext,
                                onToggleRepeat = onToggleRepeat
                            )
                            Spacer(modifier = Modifier.height(18.dp))
                            NowPlayingLyricsCard(
                                lyricsPreview = lyricsPreview,
                                onOpenLyrics = onOpenLyrics
                            )
                            if (groupedCredits.isNotEmpty()) {
                                Spacer(modifier = Modifier.height(14.dp))
                                NowPlayingCreditsCard(
                                    groupedCredits = groupedCredits,
                                    onOpenCredits = onOpenCredits
                                )
                            }
                            Spacer(modifier = Modifier.height(14.dp))
                            NowPlayingBottomBar(song = song, onOpenQueue = onOpenQueue)
                            Spacer(modifier = Modifier.height(20.dp))
                        }
                    }
                }
            } else {
                val artSize = ResponsiveLayoutPolicy.portraitArtworkMaxDp(widthDp, heightDp).dp
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .widthIn(max = 520.dp)
                        .padding(horizontal = 24.dp)
                        .verticalScroll(rememberScrollState()),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Spacer(modifier = Modifier.height(16.dp))
                    NowPlayingTopBar(
                        song = song,
                        playingContextLabel = playingContextLabel,
                        onClose = onClose,
                        onOpenSleepTimer = onOpenSleepTimer
                    )
                    Spacer(modifier = Modifier.height(20.dp))
                    NowPlayingArtwork(
                        coverUrl = song.coverUrl,
                        title = song.title,
                        isBuffering = isBuffering,
                        artworkSize = artSize
                    )
                    Spacer(modifier = Modifier.height(24.dp))
                    if (song.isLossless) {
                        NowPlayingLosslessBadge()
                        Spacer(modifier = Modifier.height(12.dp))
                    }
                    NowPlayingTrackHeader(
                        song = song,
                        onArtistClick = onArtistClick,
                        onToggleFavorite = onToggleFavorite,
                        onAddToPlaylist = onAddToPlaylist,
                        onOpenMoreOptions = onOpenMoreOptions
                    )
                    Spacer(modifier = Modifier.height(16.dp))
                    NowPlayingTransportSection(
                        sliderValue = if (isSeeking) seekPositionMs else displayPosition.toFloat(),
                        totalDuration = totalDuration.toFloat(),
                        currentFormatted = currentFormatted,
                        remainingFormatted = remainingFormatted,
                        isPlaying = isPlaying,
                        isShuffle = isShuffle,
                        repeatMode = repeatMode,
                        onSeekChange = {
                            isSeeking = true
                            seekPositionMs = it
                        },
                        onSeekFinished = {
                            isSeeking = false
                            onSeekTo(seekPositionMs.toLong())
                        },
                        onToggleShuffle = onToggleShuffle,
                        onSkipPrevious = onSkipPrevious,
                        onTogglePlayPause = onTogglePlayPause,
                        onSkipNext = onSkipNext,
                        onToggleRepeat = onToggleRepeat
                    )
                    Spacer(modifier = Modifier.height(28.dp))
                    NowPlayingLyricsCard(
                        lyricsPreview = lyricsPreview,
                        onOpenLyrics = onOpenLyrics
                    )
                    if (groupedCredits.isNotEmpty()) {
                        Spacer(modifier = Modifier.height(16.dp))
                        NowPlayingCreditsCard(
                            groupedCredits = groupedCredits,
                            onOpenCredits = onOpenCredits
                        )
                    }
                    Spacer(modifier = Modifier.height(16.dp))
                    NowPlayingBottomBar(song = song, onOpenQueue = onOpenQueue)
                    Spacer(modifier = Modifier.height(32.dp))
                }
            }
        }
    }
}

@Composable
private fun NowPlayingTopBar(
    song: Song,
    playingContextLabel: String,
    onClose: () -> Unit,
    onOpenSleepTimer: () -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        IconButton(onClick = onClose) {
            Icon(
                imageVector = Icons.Default.KeyboardArrowDown,
                contentDescription = stringResource(R.string.close),
                tint = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.size(32.dp)
            )
        }

        Column(
            modifier = Modifier
                .weight(1f)
                .padding(horizontal = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                text = playingContextLabel.ifBlank {
                    if (song.album.isNotBlank()) {
                        stringResource(R.string.player_playing_from_album)
                    } else {
                        stringResource(R.string.now_playing).uppercase()
                    }
                },
                style = MaterialTheme.typography.labelSmall.copy(
                    letterSpacing = 1.2.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                ),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = song.album.ifBlank { song.genres.firstOrNull().orEmpty().ifBlank { song.artist } },
                style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Bold),
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }

        IconButton(onClick = onOpenSleepTimer) {
            Icon(
                imageVector = Icons.Default.Timer,
                contentDescription = stringResource(R.string.sleep_timer),
                tint = MaterialTheme.colorScheme.onSurface
            )
        }
    }
}

@Composable
private fun NowPlayingArtwork(
    coverUrl: String,
    title: String,
    isBuffering: Boolean,
    artworkSize: Dp
) {
    Box(
        modifier = Modifier
            .size(artworkSize)
            .clip(RoundedCornerShape(24.dp)),
        contentAlignment = Alignment.Center
    ) {
        AsyncImage(
            model = coverUrl,
            contentDescription = title,
            modifier = Modifier.fillMaxSize(),
            contentScale = ContentScale.Crop
        )
        if (isBuffering) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.45f)),
                contentAlignment = Alignment.Center
            ) {
                CircularProgressIndicator(color = NeonViolet)
            }
        }
    }
}

@Composable
private fun NowPlayingLosslessBadge() {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .background(HiResGold.copy(alpha = 0.12f), RoundedCornerShape(8.dp))
            .padding(horizontal = 10.dp, vertical = 4.dp)
    ) {
        Text(
            text = stringResource(R.string.player_lossless_banner),
            color = HiResGold,
            fontSize = 10.sp,
            fontWeight = FontWeight.Bold,
            letterSpacing = 0.8.sp
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun NowPlayingTrackHeader(
    song: Song,
    onArtistClick: (String) -> Unit,
    onToggleFavorite: (String) -> Unit,
    onAddToPlaylist: () -> Unit,
    onOpenMoreOptions: () -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = song.title,
                style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold),
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(modifier = Modifier.height(4.dp))
            
            val artistNames = song.artists.ifEmpty { 
                if (song.artist.isNotBlank()) listOf(song.artist) else emptyList()
            }

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(0.dp),
                verticalArrangement = Arrangement.Center
            ) {
                artistNames.forEachIndexed { index, artistName ->
                    val targetArtistId = song.artistIds.getOrNull(index)?.takeIf { it.isNotBlank() } ?: if (index == 0) song.artistId.takeIf { it.isNotBlank() } else null

                    Text(
                        text = artistName,
                        style = MaterialTheme.typography.titleMedium,
                        color = CyanAccent,
                        modifier = Modifier.clickable {
                            onArtistClick( targetArtistId ?: artistName)
                        }
                    )

                    if (index < artistNames.lastIndex) {
                        Text(
                            text = ", ",
                            style = MaterialTheme.typography.titleMedium,
                            color = CyanAccent
                        )
                    }
                }
            }

            song.releaseDateMs?.let { releaseMs ->
                val formattedDate = remember(releaseMs) {
                    java.text.SimpleDateFormat("dd/MM/yyyy", java.util.Locale.getDefault())
                        .format(java.util.Date(releaseMs))
                }
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = stringResource(R.string.player_released_date, formattedDate),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.8f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }

        IconButton(onClick = { onToggleFavorite(song.id) }) {
            Icon(
                imageVector = if (song.isFavorite) Icons.Default.Favorite else Icons.Default.FavoriteBorder,
                contentDescription = stringResource(R.string.favorite),
                tint = if (song.isFavorite) NeonViolet else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(26.dp)
            )
        }

        IconButton(onClick = onAddToPlaylist) {
            Icon(
                imageVector = Icons.AutoMirrored.Filled.PlaylistAdd,
                contentDescription = stringResource(R.string.action_add_playlist),
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(26.dp)
            )
        }

        IconButton(onClick = onOpenMoreOptions) {
            Icon(
                imageVector = Icons.Default.MoreVert,
                contentDescription = stringResource(R.string.more_options),
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(26.dp)
            )
        }
    }
}

@Composable
private fun NowPlayingTransportSection(
    sliderValue: Float,
    totalDuration: Float,
    currentFormatted: String,
    remainingFormatted: String,
    isPlaying: Boolean,
    isShuffle: Boolean,
    repeatMode: RepeatMode,
    onSeekChange: (Float) -> Unit,
    onSeekFinished: () -> Unit,
    onToggleShuffle: () -> Unit,
    onSkipPrevious: () -> Unit,
    onTogglePlayPause: () -> Unit,
    onSkipNext: () -> Unit,
    onToggleRepeat: () -> Unit
) {
    Slider(
        value = sliderValue.coerceIn(0f, totalDuration),
        onValueChange = onSeekChange,
        onValueChangeFinished = onSeekFinished,
        valueRange = 0f..totalDuration,
        modifier = Modifier.fillMaxWidth(),
        colors = SliderDefaults.colors(
            thumbColor = Color.White,
            activeTrackColor = NeonViolet,
            inactiveTrackColor = MaterialTheme.colorScheme.surfaceVariant
        )
    )

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(
            text = currentFormatted,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Text(
            text = remainingFormatted,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }

    Spacer(modifier = Modifier.height(16.dp))

    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceEvenly
    ) {
        IconButton(onClick = onToggleShuffle) {
            Icon(
                imageVector = Icons.Default.Shuffle,
                contentDescription = stringResource(R.string.shuffle),
                tint = if (isShuffle) NeonViolet else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(24.dp)
            )
        }

        IconButton(onClick = onSkipPrevious) {
            Icon(
                imageVector = Icons.Default.SkipPrevious,
                contentDescription = stringResource(R.string.previous),
                tint = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.size(36.dp)
            )
        }

        Box(
            modifier = Modifier
                .size(68.dp)
                .clip(CircleShape)
                .background(NeonViolet)
                .clickable { onTogglePlayPause() },
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = if (isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                contentDescription = if (isPlaying) {
                    stringResource(R.string.pause)
                } else {
                    stringResource(R.string.play)
                },
                tint = Color.White,
                modifier = Modifier.size(36.dp)
            )
        }

        IconButton(onClick = onSkipNext) {
            Icon(
                imageVector = Icons.Default.SkipNext,
                contentDescription = stringResource(R.string.next),
                tint = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.size(36.dp)
            )
        }

        val repeatIcon = when (repeatMode) {
            RepeatMode.ONE -> Icons.Default.RepeatOne
            RepeatMode.ALL, RepeatMode.OFF -> Icons.Default.Repeat
        }
        val repeatTint = when (repeatMode) {
            RepeatMode.OFF -> MaterialTheme.colorScheme.onSurfaceVariant
            RepeatMode.ALL, RepeatMode.ONE -> NeonViolet
        }
        val repeatDescription = when (repeatMode) {
            RepeatMode.OFF -> stringResource(R.string.player_repeat_off)
            RepeatMode.ALL -> stringResource(R.string.player_repeat_all)
            RepeatMode.ONE -> stringResource(R.string.player_repeat_one)
        }
        IconButton(onClick = onToggleRepeat) {
            Icon(
                imageVector = repeatIcon,
                contentDescription = repeatDescription,
                tint = repeatTint,
                modifier = Modifier.size(24.dp)
            )
        }
    }
}

@Composable
private fun NowPlayingLyricsCard(
    lyricsPreview: LyricsPreview?,
    onOpenLyrics: () -> Unit
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onOpenLyrics() },
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = stringResource(R.string.live_synced_lyrics),
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 1.sp,
                        color = CyanAccent
                    )
                )
                Text(
                    text = stringResource(R.string.lyrics),
                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                    color = NeonViolet
                )
            }
            Spacer(modifier = Modifier.height(8.dp))
            if (lyricsPreview == null) {
                Text(
                    text = stringResource(R.string.player_no_lyrics),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            } else {
                Text(
                    text = lyricsPreview.primaryLine,
                    style = MaterialTheme.typography.bodyLarge.copy(
                        fontWeight = if (lyricsPreview.isCurrentLineActive) FontWeight.Bold else FontWeight.Medium,
                        color = if (lyricsPreview.isCurrentLineActive) {
                            MaterialTheme.colorScheme.onSurface
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        }
                    ),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                if (!lyricsPreview.secondaryLine.isNullOrBlank()) {
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = lyricsPreview.secondaryLine,
                        style = MaterialTheme.typography.bodyMedium.copy(
                            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.75f)
                        ),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

@Composable
private fun NowPlayingCreditsCard(
    groupedCredits: List<GroupedSongCredit>,
    onOpenCredits: () -> Unit
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onOpenCredits() },
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = stringResource(R.string.song_credits),
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 1.sp,
                        color = CyanAccent
                    )
                )
                Text(
                    text = stringResource(R.string.view_all),
                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                    color = NeonViolet
                )
            }
            Spacer(modifier = Modifier.height(10.dp))
            groupedCredits.take(4).forEachIndexed { idx, credit ->
                if (idx > 0) Spacer(modifier = Modifier.height(10.dp))
                Column(modifier = Modifier.fillMaxWidth()) {
                    Text(
                        text = credit.name,
                        style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = credit.rolesFormatted,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            if (groupedCredits.size > 4) {
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = stringResource(R.string.player_more_credits, groupedCredits.size - 4),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
private fun NowPlayingBottomBar(
    song: Song,
    onOpenQueue: () -> Unit
) {
    val context = LocalContext.current
    val outputDeviceLabel = remember(song.id) { resolveAudioOutputDeviceLabel(context) }
    val audioBadge = if (song.isLossless) {
        stringResource(R.string.lossless)
    } else {
        "${song.bitrateKbps} kbps"
    }
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = "$outputDeviceLabel • $audioBadge",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )

        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            LanguageTogglePill()
            IconButton(onClick = onOpenQueue) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.QueueMusic,
                    contentDescription = stringResource(R.string.queue),
                    tint = MaterialTheme.colorScheme.onSurface
                )
            }
        }
    }
}

private fun resolveAudioOutputDeviceLabel(context: Context): String {
    val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
        ?: return context.getString(R.string.player_device_default)
    val outputs = audioManager.getDevices(AudioManager.GET_DEVICES_OUTPUTS)
    val preferred = outputs.firstOrNull { device ->
        device.type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP ||
            device.type == AudioDeviceInfo.TYPE_BLE_HEADSET ||
            device.type == AudioDeviceInfo.TYPE_WIRED_HEADSET ||
            device.type == AudioDeviceInfo.TYPE_WIRED_HEADPHONES ||
            device.type == AudioDeviceInfo.TYPE_USB_HEADSET
    } ?: outputs.firstOrNull { it.type == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER }
    return when (preferred?.type) {
        AudioDeviceInfo.TYPE_BLUETOOTH_A2DP,
        AudioDeviceInfo.TYPE_BLE_HEADSET -> preferred.productName?.toString()?.takeIf { it.isNotBlank() }
            ?: context.getString(R.string.player_device_bluetooth)
        AudioDeviceInfo.TYPE_WIRED_HEADSET,
        AudioDeviceInfo.TYPE_WIRED_HEADPHONES -> context.getString(R.string.player_device_wired)
        AudioDeviceInfo.TYPE_USB_HEADSET -> preferred.productName?.toString()?.takeIf { it.isNotBlank() }
            ?: context.getString(R.string.player_device_usb)
        else -> context.getString(R.string.player_device_speaker)
    }
}

@Preview(showBackground = true, backgroundColor = 0xFF111015, showSystemUi = true)
@Composable
private fun NowPlayingScreenPreview() {
    MelodiaTheme {
        NowPlayingScreen(
            song = Song(
                id = "preview_1",
                title = "Midnight Echoes",
                artist = "M83",
                artistId = "a1",
                album = "After Hours",
                albumId = "al1",
                durationSec = 214,
                coverUrl = "",
                audioUrl = ""
            ),
            isPlaying = true,
            isBuffering = false,
            currentPositionMs = 84000L,
            durationMs = 214000L,
            isShuffle = false,
            repeatMode = RepeatMode.OFF,
            onClose = {},
            onTogglePlayPause = {},
            onSeekTo = {},
            onSkipNext = {},
            onSkipPrevious = {},
            onToggleShuffle = {},
            onToggleRepeat = {},
            onToggleFavorite = {},
            onOpenLyrics = {},
            onOpenQueue = {},
            onOpenSleepTimer = {}
        )
    }
}
