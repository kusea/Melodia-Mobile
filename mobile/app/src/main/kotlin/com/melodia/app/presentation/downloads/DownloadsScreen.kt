package com.melodia.app.presentation.downloads

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.CloudDownload
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.DownloadDone
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.SaveAlt
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.melodia.app.R
import com.melodia.app.data.local.downloads.DownloadGuardPolicy
import com.melodia.app.domain.model.DownloadStatus
import com.melodia.app.domain.model.DownloadTask
import com.melodia.app.domain.model.Song
import com.melodia.app.domain.repository.StorageInfo
import com.melodia.app.presentation.common.LanguageTogglePill
import com.melodia.app.presentation.common.ResponsiveCenteredContainer
import com.melodia.app.presentation.common.SongItemRow
import com.melodia.app.presentation.theme.CyanAccent
import com.melodia.app.presentation.theme.DarkBackground
import com.melodia.app.presentation.theme.DarkSurfaceElevated
import com.melodia.app.presentation.theme.DeepVioletSeed
import com.melodia.app.presentation.theme.HiResGold
import com.melodia.app.presentation.theme.NeonViolet

@Composable
fun DownloadsScreen(
    downloadedSongs: List<Song>,
    activeTasks: List<DownloadTask>,
    storageInfo: StorageInfo,
    onSongClick: (Song) -> Unit,
    onSongMoreClick: (Song) -> Unit,
    onShuffleAll: () -> Unit,
    onDeleteDownload: (String) -> Unit = {},
    onPauseTask: (String) -> Unit = {},
    onCancelTask: (String) -> Unit = {},
    onRetryDownload: (String) -> Unit = {},
    onExportMp3: (Song) -> Unit = {},
    isStandaloneOfflineMode: Boolean = false,
    onBackToAuth: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    var selectedFilter by remember { mutableStateOf("All") }
    val lowStorage = storageInfo.freeBytes > 0L && !DownloadGuardPolicy.hasSufficientStorage(storageInfo.freeBytes)
    val totalBytes = (storageInfo.melodiaUsedBytes + storageInfo.otherUsedBytes + storageInfo.freeBytes).coerceAtLeast(1L)
    val melodiaWeight = (storageInfo.melodiaUsedBytes.toFloat() / totalBytes).coerceAtLeast(0.02f)
    val otherWeight = (storageInfo.otherUsedBytes.toFloat() / totalBytes).coerceAtLeast(0.02f)
    val freeWeight = (storageInfo.freeBytes.toFloat() / totalBytes).coerceAtLeast(0.02f)

    Surface(
        modifier = modifier.fillMaxSize(),
        color = MaterialTheme.colorScheme.background
    ) {
        ResponsiveCenteredContainer {
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(bottom = 80.dp)
            ) {
            if (isStandaloneOfflineMode) {
                item {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        TextButton(
                            onClick = onBackToAuth,
                            modifier = Modifier.heightIn(min = 48.dp)
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                                contentDescription = null,
                                tint = NeonViolet
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = stringResource(R.string.downloads_back_to_signin),
                                color = NeonViolet,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                        LanguageTogglePill()
                    }
                }
            }

            // Header
            item {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp, vertical = 16.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column {
                            Text(
                                text = stringResource(R.string.downloads),
                                style = MaterialTheme.typography.headlineMedium.copy(fontWeight = FontWeight.Bold),
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = stringResource(R.string.items_available_offline, downloadedSongs.size),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        if (!isStandaloneOfflineMode) {
                            LanguageTogglePill()
                        }
                    }
                    Spacer(modifier = Modifier.height(16.dp))

                    // Dynamic Offline Status Banner
                    val failedCount = activeTasks.count { it.status == DownloadStatus.FAILED }
                    val inProgressCount = activeTasks.count {
                        it.status == DownloadStatus.DOWNLOADING || it.status == DownloadStatus.QUEUED
                    }
                    val pausedCount = activeTasks.count { it.status == DownloadStatus.PAUSED }
                    val hasFailed = failedCount > 0
                    val hasInProgress = inProgressCount > 0
                    val hasPaused = pausedCount > 0
                    val bannerIcon = when {
                        hasFailed -> Icons.Default.Warning
                        hasInProgress -> Icons.Default.CloudDownload
                        hasPaused -> Icons.Default.Pause
                        downloadedSongs.isNotEmpty() -> Icons.Default.CheckCircle
                        else -> Icons.Default.DownloadDone
                    }
                    val bannerTint = when {
                        hasFailed -> HiResGold
                        hasInProgress -> NeonViolet
                        hasPaused -> CyanAccent
                        downloadedSongs.isNotEmpty() -> CyanAccent
                        else -> MaterialTheme.colorScheme.onSurfaceVariant
                    }
                    val bannerTitle = when {
                        hasFailed -> stringResource(R.string.downloads_banner_failed)
                        hasInProgress -> stringResource(R.string.downloads_banner_in_progress)
                        hasPaused -> stringResource(R.string.downloads_banner_paused)
                        downloadedSongs.isNotEmpty() -> stringResource(R.string.offline_mode_ready)
                        else -> stringResource(R.string.downloads_banner_empty)
                    }
                    val bannerSubtitle = when {
                        hasFailed -> stringResource(R.string.downloads_banner_failed_sub)
                        hasInProgress -> stringResource(R.string.downloads_banner_in_progress_sub, inProgressCount)
                        hasPaused -> stringResource(R.string.downloads_banner_paused_sub, pausedCount)
                        downloadedSongs.isNotEmpty() -> stringResource(R.string.all_cached_ready)
                        else -> stringResource(R.string.downloads_banner_empty_sub)
                    }

                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(16.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(16.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = bannerIcon,
                                contentDescription = bannerTitle,
                                tint = bannerTint,
                                modifier = Modifier.size(28.dp)
                            )
                            Spacer(modifier = Modifier.width(16.dp))
                            Column {
                                Text(
                                    text = bannerTitle,
                                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Text(
                                    text = bannerSubtitle,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(12.dp))

                    val filterOptions = listOf("All", "Completed", "Active")
                    LazyRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        items(filterOptions) { filter ->
                            val filterLabel = when (filter) {
                                "Completed" -> stringResource(R.string.downloads_filter_completed)
                                "Active" -> stringResource(R.string.downloads_filter_active)
                                else -> stringResource(R.string.all_filter)
                            }
                            FilterChip(
                                selected = selectedFilter == filter,
                                onClick = { selectedFilter = filter },
                                label = { Text(filterLabel) },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = NeonViolet,
                                    selectedLabelColor = Color.White,
                                    containerColor = MaterialTheme.colorScheme.surface
                                ),
                                shape = RoundedCornerShape(20.dp)
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(16.dp))

                    // Storage Breakdown (Figma Page 8)
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(16.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
                    ) {
                        Column(modifier = Modifier.padding(16.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    text = stringResource(R.string.device_storage),
                                    style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Bold),
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Text(
                                    text = if (storageInfo.isWifiOnly) {
                                        stringResource(R.string.wifi_only)
                                    } else {
                                        stringResource(R.string.downloads_network_wifi_cellular)
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = CyanAccent
                                )
                            }
                            Spacer(modifier = Modifier.height(8.dp))

                            // Storage Bar
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(10.dp)
                                    .clip(RoundedCornerShape(5.dp))
                            ) {
                                Box(
                                    modifier = Modifier
                                        .weight(melodiaWeight)
                                        .background(NeonViolet)
                                )
                                Box(
                                    modifier = Modifier
                                        .weight(otherWeight)
                                        .background(DeepVioletSeed)
                                )
                                Box(
                                    modifier = Modifier
                                        .weight(freeWeight)
                                        .background(Color(0xFF333042))
                                )
                            }

                            Spacer(modifier = Modifier.height(8.dp))
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    text = stringResource(R.string.melodia_storage, formatBytes(storageInfo.melodiaUsedBytes)),
                                    fontSize = 11.sp,
                                    color = NeonViolet
                                )
                                Text(
                                    text = stringResource(R.string.downloads_other_storage, formatBytes(storageInfo.otherUsedBytes)),
                                    fontSize = 11.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Text(
                                    text = stringResource(R.string.free_storage, formatBytes(storageInfo.freeBytes)),
                                    fontSize = 11.sp,
                                    color = Color(0xFF71717A)
                                )
                            }
                            if (lowStorage) {
                                Spacer(modifier = Modifier.height(8.dp))
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Icon(
                                        imageVector = Icons.Default.Warning,
                                        contentDescription = null,
                                        tint = HiResGold,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(
                                        text = stringResource(R.string.downloads_low_storage),
                                        fontSize = 11.sp,
                                        color = HiResGold
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // Active Downloads Progress (Figma Page 13)
            if ((selectedFilter == "All" || selectedFilter == "Active") && activeTasks.isNotEmpty()) {
                item {
                    Text(
                        text = stringResource(R.string.downloads_active_header, activeTasks.size),
                        style = MaterialTheme.typography.labelSmall.copy(
                            letterSpacing = 1.2.sp,
                            fontWeight = FontWeight.Bold,
                            color = CyanAccent
                        ),
                        modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp)
                    )
                }

                items(activeTasks) { task ->
                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 20.dp, vertical = 4.dp),
                        shape = RoundedCornerShape(12.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
                    ) {
                        Column(modifier = Modifier.padding(14.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = task.title,
                                    style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                                    color = MaterialTheme.colorScheme.onSurface,
                                    modifier = Modifier.weight(1f)
                                )
                                Text(
                                    text = if (task.status == DownloadStatus.FAILED) {
                                        stringResource(R.string.downloads_failed_badge)
                                    } else {
                                        "${task.progressPercent}%"
                                    },
                                    color = if (task.status == DownloadStatus.FAILED) MaterialTheme.colorScheme.error else CyanAccent,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 12.sp
                                )
                                when (task.status) {
                                    DownloadStatus.FAILED -> {
                                        IconButton(
                                            onClick = { onRetryDownload(task.songId) },
                                            modifier = Modifier.size(48.dp)
                                        ) {
                                            Icon(
                                                imageVector = Icons.Default.Refresh,
                                                contentDescription = stringResource(R.string.downloads_retry_cd),
                                                tint = NeonViolet,
                                                modifier = Modifier.size(20.dp)
                                            )
                                        }
                                    }
                                    DownloadStatus.PAUSED -> {
                                        IconButton(
                                            onClick = { onRetryDownload(task.songId) },
                                            modifier = Modifier.size(48.dp)
                                        ) {
                                            Icon(
                                                imageVector = Icons.Default.PlayArrow,
                                                contentDescription = stringResource(R.string.downloads_resume_cd),
                                                tint = NeonViolet,
                                                modifier = Modifier.size(20.dp)
                                            )
                                        }
                                    }
                                    DownloadStatus.DOWNLOADING, DownloadStatus.QUEUED -> {
                                        IconButton(
                                            onClick = { onPauseTask(task.songId) },
                                            modifier = Modifier.size(48.dp)
                                        ) {
                                            Icon(
                                                imageVector = Icons.Default.Pause,
                                                contentDescription = stringResource(R.string.downloads_pause_cd),
                                                tint = CyanAccent,
                                                modifier = Modifier.size(20.dp)
                                            )
                                        }
                                    }
                                    DownloadStatus.COMPLETED -> Unit
                                }
                                IconButton(
                                    onClick = { onCancelTask(task.songId) },
                                    modifier = Modifier.size(48.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Close,
                                        contentDescription = stringResource(R.string.downloads_cancel_cd),
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.size(20.dp)
                                    )
                                }
                            }
                            val statusLabel = when (task.status) {
                                DownloadStatus.QUEUED -> stringResource(R.string.downloads_status_queued)
                                DownloadStatus.DOWNLOADING -> stringResource(R.string.downloads_status_downloading)
                                DownloadStatus.PAUSED -> stringResource(R.string.downloads_status_paused)
                                DownloadStatus.COMPLETED -> stringResource(R.string.downloads_status_completed)
                                DownloadStatus.FAILED -> stringResource(R.string.downloads_status_failed)
                            }
                            val speedText = if (task.speedBytesPerSec > 0L) {
                                " • ${formatBytes(task.speedBytesPerSec)}/s"
                            } else {
                                ""
                            }
                            Text(
                                text = "${task.artist} • $statusLabel$speedText",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Spacer(modifier = Modifier.height(8.dp))
                            LinearProgressIndicator(
                                progress = { task.progressPercent / 100f },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(4.dp)
                                    .clip(RoundedCornerShape(2.dp)),
                                color = NeonViolet,
                                trackColor = MaterialTheme.colorScheme.surfaceVariant
                            )
                        }
                    }
                }

                item { Spacer(modifier = Modifier.height(16.dp)) }
            }

            // Shuffle All Button
            if (selectedFilter == "All" || selectedFilter == "Completed") {
                item {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = stringResource(R.string.downloads_completed_header, downloadedSongs.size),
                        style = MaterialTheme.typography.labelSmall.copy(
                            letterSpacing = 1.2.sp,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    )
                    Button(
                        onClick = onShuffleAll,
                        enabled = downloadedSongs.isNotEmpty(),
                        colors = ButtonDefaults.buttonColors(containerColor = NeonViolet),
                        shape = RoundedCornerShape(20.dp),
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Shuffle,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(stringResource(R.string.shuffle_all), fontSize = 12.sp)
                    }
                }
            }

            if (downloadedSongs.isEmpty()) {
                item {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 24.dp, vertical = 32.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Text(
                            text = stringResource(R.string.downloads_nothing_title),
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = stringResource(R.string.downloads_nothing_desc),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            } else {
                // Downloaded Songs List
                items(downloadedSongs) { song ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(modifier = Modifier.weight(1f)) {
                            SongItemRow(
                                song = song,
                                onSongClick = { onSongClick(song) },
                                onMoreClick = { onSongMoreClick(song) }
                            )
                        }
                        IconButton(onClick = { onExportMp3(song) }) {
                            Icon(
                                imageVector = Icons.Default.SaveAlt,
                                contentDescription = stringResource(R.string.downloads_export_mp3_cd),
                                tint = CyanAccent
                            )
                        }
                        IconButton(onClick = { onDeleteDownload(song.id) }) {
                            Icon(
                                imageVector = Icons.Default.Delete,
                                contentDescription = stringResource(R.string.downloads_remove_cd),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
            } else if (selectedFilter == "Active" && activeTasks.isEmpty()) {
                item {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 24.dp, vertical = 32.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Text(
                            text = stringResource(R.string.downloads_no_active),
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                }
            }
        }
        }
    }
}

private fun formatBytes(bytes: Long): String {
    if (bytes <= 0L) return "0 MB"
    val mb = bytes / (1024.0 * 1024.0)
    return if (mb >= 1024.0) "%.1f GB".format(mb / 1024.0) else "%.1f MB".format(mb)
}
