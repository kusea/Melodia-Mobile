package com.melodia.app.presentation.library

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.DragHandle
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import coil.compose.AsyncImage
import com.melodia.app.R
import com.melodia.app.data.local.preferences.AppLocaleManager
import com.melodia.app.presentation.common.rememberTranslatedText
import com.melodia.app.domain.model.Playlist
import com.melodia.app.domain.model.Song
import com.melodia.app.presentation.common.LanguageTogglePill
import com.melodia.app.presentation.common.SongItemRow
import com.melodia.app.presentation.theme.HiResGold
import com.melodia.app.presentation.theme.NeonViolet
import kotlinx.coroutines.delay

private data class ReorderableTrackItem(
    val instanceId: Long,
    val song: Song
)

@Composable
fun PlaylistDetailScreen(
    playlist: Playlist?,
    onBack: () -> Unit,
    onSongClick: (Song) -> Unit,
    onSongMoreClick: (Song) -> Unit,
    onPlayAll: () -> Unit,
    onShuffleAll: () -> Unit,
    onDownloadAll: () -> Unit = {},
    isUserPlaylist: Boolean = false,
    onUpdatePlaylist: ((String, String, Boolean) -> Unit)? = null,
    onDeletePlaylist: (() -> Unit)? = null,
    onRemoveSong: ((Song) -> Unit)? = null,
    onRemoveSongAt: ((Int) -> Unit)? = null,
    onReorderSongs: ((Int, Int) -> Unit)? = null,
    onAddSongToPlaylist: ((String) -> Unit)? = null,
    availableCatalogSongs: List<Song> = emptyList(),
    modifier: Modifier = Modifier
) {
    if (playlist == null) {
        Surface(
            modifier = modifier.fillMaxSize(),
            color = MaterialTheme.colorScheme.background
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(20.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(
                        onClick = onBack,
                        modifier = Modifier.size(48.dp)
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(R.string.nav_back),
                            tint = MaterialTheme.colorScheme.onSurface
                        )
                    }
                    LanguageTogglePill()
                }
                Spacer(modifier = Modifier.height(24.dp))
                Text(
                    text = stringResource(R.string.playlist_not_found),
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                    color = MaterialTheme.colorScheme.onSurface
                )
            }
        }
        return
    }

    var showEditDialog by remember(playlist.id) { mutableStateOf(false) }
    var showDeleteConfirm by remember(playlist.id) { mutableStateOf(false) }
    var isEditingOrder by remember(playlist.id) { mutableStateOf(false) }
    var showAddSongsDialog by remember(playlist.id) { mutableStateOf(false) }

    val density = LocalDensity.current
    val defaultRowHeightPx = remember(density) { with(density) { 64.dp.toPx() } }
    val rowHeights = remember(playlist.id) { mutableStateMapOf<Long, Float>() }
    var nextInstanceId by remember(playlist.id) { mutableLongStateOf(0L) }
    var localTracks by remember(playlist.id) {
        mutableStateOf(
            playlist.songs.map { song ->
                ReorderableTrackItem(instanceId = nextInstanceId++, song = song)
            }
        )
    }
    var draggedInstanceId by remember(playlist.id) { mutableStateOf<Long?>(null) }
    var initialDragIndex by remember(playlist.id) { mutableIntStateOf(-1) }
    var activeDragIndex by remember(playlist.id) { mutableIntStateOf(-1) }
    var dragOffsetY by remember(playlist.id) { mutableFloatStateOf(0f) }
    var pendingExpectedSongIds by remember(playlist.id) { mutableStateOf<List<String>?>(null) }
    var preCommitSongIds by remember(playlist.id) { mutableStateOf<List<String>?>(null) }

    LaunchedEffect(playlist.songs.size) {
        if (playlist.songs.size <= 1) {
            isEditingOrder = false
        }
    }

    LaunchedEffect(playlist.songs, draggedInstanceId) {
        if (draggedInstanceId != null) return@LaunchedEffect
        val incomingIds = playlist.songs.map { it.id }
        val expected = pendingExpectedSongIds
        if (expected != null) {
            when (incomingIds) {
                expected -> {
                    pendingExpectedSongIds = null
                    preCommitSongIds = null
                    localTracks = localTracks.zip(playlist.songs).map { (item, song) ->
                        item.copy(song = song)
                    }
                }
                preCommitSongIds -> {
                    // Snapshot still reflects pre-commit state while async update is in flight.
                }
                else -> {
                    pendingExpectedSongIds = null
                    preCommitSongIds = null
                    localTracks = playlist.songs.map { song ->
                        ReorderableTrackItem(instanceId = nextInstanceId++, song = song)
                    }
                }
            }
        } else if (localTracks.map { it.song.id } != incomingIds) {
            localTracks = playlist.songs.map { song ->
                ReorderableTrackItem(instanceId = nextInstanceId++, song = song)
            }
        } else if (localTracks.map { it.song } != playlist.songs) {
            localTracks = localTracks.zip(playlist.songs).map { (item, song) ->
                item.copy(song = song)
            }
        }
    }

    LaunchedEffect(pendingExpectedSongIds) {
        if (pendingExpectedSongIds != null) {
            delay(2000)
            pendingExpectedSongIds = null
            preCommitSongIds = null
            if (draggedInstanceId == null) {
                localTracks = playlist.songs.map { song ->
                    ReorderableTrackItem(instanceId = nextInstanceId++, song = song)
                }
            }
        }
    }

    val currentPlaylistSongs by rememberUpdatedState(playlist.songs)

    val moveTrackByInstanceId: (Long, Int) -> Unit = { instanceId, delta ->
        val fromIndex = localTracks.indexOfFirst { it.instanceId == instanceId }
        val toIndex = fromIndex + delta
        if (onReorderSongs != null &&
            fromIndex in localTracks.indices &&
            toIndex in localTracks.indices &&
            fromIndex != toIndex
        ) {
            val mutable = localTracks.toMutableList()
            val moved = mutable.removeAt(fromIndex)
            mutable.add(toIndex, moved)
            preCommitSongIds = currentPlaylistSongs.map { it.id }
            pendingExpectedSongIds = mutable.map { it.song.id }
            localTracks = mutable
            onReorderSongs(fromIndex, toIndex)
        }
    }

    Surface(
        modifier = modifier.fillMaxSize(),
        color = MaterialTheme.colorScheme.background
    ) {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(bottom = 80.dp)
        ) {
            // Header Image & Back Button
            item {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(280.dp)
                        .background(MaterialTheme.colorScheme.surfaceVariant),
                    contentAlignment = Alignment.Center
                ) {
                    val coverModel = playlist.coverUrl.ifBlank { playlist.songs.firstOrNull()?.coverUrl.orEmpty() }
                    if (coverModel.isNotBlank()) {
                        AsyncImage(
                            model = coverModel,
                            contentDescription = playlist.name,
                            modifier = Modifier.fillMaxSize(),
                            contentScale = ContentScale.Crop
                        )
                    } else {
                        Icon(
                            imageVector = Icons.Default.MusicNote,
                            contentDescription = playlist.name,
                            tint = NeonViolet,
                            modifier = Modifier.size(72.dp)
                        )
                    }
                    IconButton(
                        onClick = onBack,
                        modifier = Modifier
                            .padding(16.dp)
                            .size(48.dp)
                            .clip(CircleShape)
                            .background(Color.Black.copy(alpha = 0.5f))
                            .align(Alignment.TopStart)
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(R.string.nav_back),
                            tint = Color.White
                        )
                    }
                    LanguageTogglePill(
                        onDarkOverlay = true,
                        modifier = Modifier
                            .padding(16.dp)
                            .align(Alignment.TopEnd)
                    )
                }
            }

            // Playlist Metadata
            item {
                Column(modifier = Modifier.padding(20.dp)) {
                    val isAllLossless = playlist.songs.isNotEmpty() && playlist.songs.all { it.isLossless }
                    val badgeText = when {
                        isAllLossless -> stringResource(R.string.playlist_badge_lossless)
                        playlist.isPublic -> stringResource(R.string.playlist_badge_public)
                        else -> stringResource(R.string.playlist_badge_private)
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = badgeText,
                            color = HiResGold,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier
                                .background(HiResGold.copy(alpha = 0.15f), RoundedCornerShape(4.dp))
                                .padding(horizontal = 6.dp, vertical = 2.dp)
                        )
                    }
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = playlist.name,
                        style = MaterialTheme.typography.headlineMedium.copy(fontWeight = FontWeight.Bold),
                        color = MaterialTheme.colorScheme.onSurface
                    )

                    val lang by AppLocaleManager.languageFlow.collectAsState()
                    val localizedDescription = rememberTranslatedText(playlist.localizedDescription(lang))
                    if (localizedDescription.isNotBlank()) {
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = localizedDescription,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Spacer(modifier = Modifier.height(20.dp))

                    // Action Controls
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            IconButton(
                                onClick = onShuffleAll,
                                modifier = Modifier.size(48.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Shuffle,
                                    contentDescription = stringResource(R.string.shuffle),
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(28.dp)
                                )
                            }
                            IconButton(
                                onClick = onDownloadAll,
                                modifier = Modifier.size(48.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Download,
                                    contentDescription = stringResource(R.string.playlist_download_all),
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(28.dp)
                                )
                            }
                            if (isUserPlaylist && onUpdatePlaylist != null) {
                                IconButton(
                                    onClick = { showEditDialog = true },
                                    modifier = Modifier.size(48.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Edit,
                                        contentDescription = stringResource(R.string.playlist_edit_title),
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.size(24.dp)
                                    )
                                }
                            }
                            if (isUserPlaylist && onDeletePlaylist != null) {
                                IconButton(
                                    onClick = { showDeleteConfirm = true },
                                    modifier = Modifier.size(48.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Delete,
                                        contentDescription = stringResource(R.string.playlist_delete_title),
                                        tint = MaterialTheme.colorScheme.error,
                                        modifier = Modifier.size(26.dp)
                                    )
                                }
                            }
                        }

                        // Play Button
                        Box(
                            modifier = Modifier
                                .size(56.dp)
                                .clip(CircleShape)
                                .background(NeonViolet)
                                .clickable { onPlayAll() },
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Default.PlayArrow,
                                contentDescription = stringResource(R.string.play),
                                tint = Color.White,
                                modifier = Modifier.size(32.dp)
                            )
                        }
                    }

                    if (isUserPlaylist && onAddSongToPlaylist != null) {
                        Spacer(modifier = Modifier.height(14.dp))
                        OutlinedButton(
                            onClick = { showAddSongsDialog = true },
                            shape = RoundedCornerShape(24.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .defaultMinSize(minHeight = 48.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Add,
                                contentDescription = null,
                                tint = NeonViolet,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = stringResource(R.string.action_add_songs),
                                color = NeonViolet,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }
            }

            // Songs Header
            item {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = stringResource(R.string.tracks_count_parens, playlist.songs.size),
                        style = MaterialTheme.typography.labelSmall.copy(
                            letterSpacing = 1.2.sp,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    )
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (isUserPlaylist && onAddSongToPlaylist != null && playlist.songs.isNotEmpty()) {
                            TextButton(
                                onClick = { showAddSongsDialog = true },
                                modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Add,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp),
                                    tint = NeonViolet
                                )
                                Spacer(modifier = Modifier.width(4.dp))
                                Text(
                                    text = stringResource(R.string.action_add_songs),
                                    color = NeonViolet,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                        }
                        if (isUserPlaylist && onReorderSongs != null && playlist.songs.size > 1) {
                            TextButton(
                                onClick = { isEditingOrder = !isEditingOrder },
                                modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                            ) {
                                Text(
                                    text = if (isEditingOrder) {
                                        stringResource(R.string.done)
                                    } else {
                                        stringResource(R.string.playlist_edit_order)
                                    },
                                    color = NeonViolet,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                        }
                    }
                }
            }

            // Empty State or Songs List
            if (playlist.songs.isEmpty()) {
                item {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 24.dp, vertical = 32.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Icon(
                            imageVector = Icons.Default.MusicNote,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(48.dp)
                        )
                        Spacer(modifier = Modifier.height(12.dp))
                        Text(
                            text = stringResource(R.string.playlist_empty_title),
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = if (isUserPlaylist) {
                                stringResource(R.string.playlist_empty_user_desc)
                            } else {
                                stringResource(R.string.playlist_empty_curated_desc)
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center
                        )
                        if (isUserPlaylist && onAddSongToPlaylist != null) {
                            Spacer(modifier = Modifier.height(16.dp))
                            Button(
                                onClick = { showAddSongsDialog = true },
                                colors = ButtonDefaults.buttonColors(containerColor = NeonViolet),
                                modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Add,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(stringResource(R.string.action_add_songs))
                            }
                        }
                    }
                }
            } else {
                itemsIndexed(
                    items = localTracks,
                    key = { _, item -> item.instanceId }
                ) { index, item ->
                    val song = item.song
                    val isDragging = isEditingOrder && draggedInstanceId == item.instanceId
                    val rowBackground = if (isDragging) {
                        MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.75f)
                    } else {
                        Color.Transparent
                    }

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .zIndex(if (isDragging) 1f else 0f)
                            .graphicsLayer {
                                translationY = if (isDragging) dragOffsetY else 0f
                                shadowElevation = if (isDragging) 8f else 0f
                            }
                            .background(rowBackground)
                            .onSizeChanged { size ->
                                if (size.height > 0) {
                                    rowHeights[item.instanceId] = size.height.toFloat()
                                }
                            }
                            .then(
                                if (isEditingOrder && isUserPlaylist && onReorderSongs != null) {
                                    val moveUpLabel = stringResource(R.string.queue_move_up)
                                    val moveDownLabel = stringResource(R.string.queue_move_down)
                                    Modifier.semantics {
                                        val actions = mutableListOf<CustomAccessibilityAction>()
                                        if (index > 0) {
                                            actions.add(
                                                CustomAccessibilityAction(moveUpLabel) {
                                                    moveTrackByInstanceId(item.instanceId, -1)
                                                    true
                                                }
                                            )
                                        }
                                        if (index < localTracks.lastIndex) {
                                            actions.add(
                                                CustomAccessibilityAction(moveDownLabel) {
                                                    moveTrackByInstanceId(item.instanceId, 1)
                                                    true
                                                }
                                            )
                                        }
                                        customActions = actions
                                    }
                                } else {
                                    Modifier
                                }
                            ),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (isEditingOrder && isUserPlaylist && onReorderSongs != null) {
                            val finishDrag = {
                                if (draggedInstanceId == item.instanceId) {
                                    val fromIdx = initialDragIndex
                                    val toIdx = activeDragIndex
                                    draggedInstanceId = null
                                    initialDragIndex = -1
                                    activeDragIndex = -1
                                    dragOffsetY = 0f
                                    if (fromIdx != -1 && toIdx != -1 && fromIdx != toIdx) {
                                        preCommitSongIds = currentPlaylistSongs.map { it.id }
                                        pendingExpectedSongIds = localTracks.map { it.song.id }
                                        onReorderSongs(fromIdx, toIdx)
                                    }
                                }
                            }
                            ReorderablePlaylistTrackRow(
                                song = song,
                                index = index,
                                totalCount = localTracks.size,
                                onMoveUp = { moveTrackByInstanceId(item.instanceId, -1) },
                                onMoveDown = { moveTrackByInstanceId(item.instanceId, 1) },
                                dragModifier = Modifier
                                    .size(48.dp)
                                    .pointerInput(item.instanceId) {
                                        detectVerticalDragGestures(
                                            onDragStart = {
                                                val startIdx = localTracks.indexOfFirst {
                                                    it.instanceId == item.instanceId
                                                }
                                                if (startIdx != -1) {
                                                    draggedInstanceId = item.instanceId
                                                    initialDragIndex = startIdx
                                                    activeDragIndex = startIdx
                                                    dragOffsetY = 0f
                                                }
                                            },
                                            onVerticalDrag = { change, dragAmount ->
                                                change.consume()
                                                if (draggedInstanceId != item.instanceId) return@detectVerticalDragGestures
                                                dragOffsetY += dragAmount
                                                var workingList = localTracks
                                                var currentIdx = activeDragIndex
                                                var changed = false
                                                while (true) {
                                                    val currentRowHeight =
                                                        (rowHeights[item.instanceId] ?: defaultRowHeightPx)
                                                            .coerceAtLeast(1f)
                                                    val threshold = currentRowHeight * 0.5f
                                                    if (dragOffsetY > threshold && currentIdx < workingList.lastIndex) {
                                                        val nextIdx = currentIdx + 1
                                                        val swappedHeight =
                                                            (rowHeights[workingList[nextIdx].instanceId]
                                                                ?: currentRowHeight).coerceAtLeast(1f)
                                                        val mutable = workingList.toMutableList()
                                                        val moved = mutable.removeAt(currentIdx)
                                                        mutable.add(nextIdx, moved)
                                                        workingList = mutable
                                                        currentIdx = nextIdx
                                                        dragOffsetY -= swappedHeight
                                                        changed = true
                                                    } else if (dragOffsetY < -threshold && currentIdx > 0) {
                                                        val prevIdx = currentIdx - 1
                                                        val swappedHeight =
                                                            (rowHeights[workingList[prevIdx].instanceId]
                                                                ?: currentRowHeight).coerceAtLeast(1f)
                                                        val mutable = workingList.toMutableList()
                                                        val moved = mutable.removeAt(currentIdx)
                                                        mutable.add(prevIdx, moved)
                                                        workingList = mutable
                                                        currentIdx = prevIdx
                                                        dragOffsetY += swappedHeight
                                                        changed = true
                                                    } else {
                                                        break
                                                    }
                                                }
                                                if (changed) {
                                                    localTracks = workingList
                                                    activeDragIndex = currentIdx
                                                }
                                            },
                                            onDragEnd = finishDrag,
                                            onDragCancel = finishDrag
                                        )
                                    }
                            )
                        } else {
                            Box(modifier = Modifier.weight(1f)) {
                                SongItemRow(
                                    song = song,
                                    indexNumber = index + 1,
                                    onSongClick = { onSongClick(song) },
                                    onMoreClick = { onSongMoreClick(song) }
                                )
                            }
                            if (isUserPlaylist && (onRemoveSongAt != null || onRemoveSong != null)) {
                                IconButton(
                                    onClick = { onRemoveSongAt?.invoke(index) ?: onRemoveSong?.invoke(song) },
                                    modifier = Modifier.size(48.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Close,
                                        contentDescription = stringResource(R.string.playlist_remove_song, song.title),
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showEditDialog && onUpdatePlaylist != null) {
        PlaylistDetailsDialog(
            title = stringResource(R.string.playlist_edit_title),
            initialName = playlist.name,
            initialDescription = playlist.description,
            initialIsPublic = playlist.isPublic,
            onDismiss = { showEditDialog = false },
            onConfirm = { name, desc, isPublic ->
                onUpdatePlaylist(name, desc, isPublic)
                showEditDialog = false
            }
        )
    }

    if (showDeleteConfirm && onDeletePlaylist != null) {
        DeletePlaylistConfirmDialog(
            playlistName = playlist.name,
            onDismiss = { showDeleteConfirm = false },
            onConfirm = {
                showDeleteConfirm = false
                onDeletePlaylist()
            }
        )
    }

    if (showAddSongsDialog && onAddSongToPlaylist != null) {
        CatalogSongPickerDialog(
            catalogSongs = availableCatalogSongs,
            existingSongIds = playlist.songs.map { it.id }.toSet(),
            onAddSong = onAddSongToPlaylist,
            onDismiss = { showAddSongsDialog = false }
        )
    }
}

@Composable
private fun ReorderablePlaylistTrackRow(
    song: Song,
    index: Int,
    totalCount: Int,
    onMoveUp: () -> Unit,
    onMoveDown: () -> Unit,
    dragModifier: Modifier
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 16.dp, end = 8.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = "${index + 1}",
            style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Bold),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.width(28.dp)
        )
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = song.title,
                style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.SemiBold),
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = "${song.artist} • ${song.durationFormatted}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        IconButton(
            onClick = onMoveUp,
            enabled = index > 0,
            modifier = Modifier.size(48.dp)
        ) {
            Icon(
                imageVector = Icons.Default.KeyboardArrowUp,
                contentDescription = stringResource(R.string.queue_move_up),
                tint = if (index > 0) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.35f)
            )
        }
        IconButton(
            onClick = onMoveDown,
            enabled = index < totalCount - 1,
            modifier = Modifier.size(48.dp)
        ) {
            Icon(
                imageVector = Icons.Default.KeyboardArrowDown,
                contentDescription = stringResource(R.string.queue_move_down),
                tint = if (index < totalCount - 1) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.35f)
            )
        }
        Box(
            modifier = dragModifier,
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = Icons.Default.DragHandle,
                contentDescription = stringResource(R.string.playlist_reorder_song, song.title),
                tint = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun CatalogSongPickerDialog(
    catalogSongs: List<Song>,
    existingSongIds: Set<String>,
    onAddSong: (String) -> Unit,
    onDismiss: () -> Unit
) {
    var searchQuery by remember { mutableStateOf("") }
    val filteredSongs = remember(catalogSongs, searchQuery) {
        val q = searchQuery.trim()
        if (q.isEmpty()) catalogSongs
        else catalogSongs.filter {
            it.title.contains(q, ignoreCase = true) ||
                it.artist.contains(q, ignoreCase = true) ||
                it.album.contains(q, ignoreCase = true)
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                text = stringResource(R.string.action_add_songs),
                fontWeight = FontWeight.Bold
            )
        },
        text = {
            Column(modifier = Modifier.fillMaxWidth()) {
                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = { searchQuery = it },
                    label = { Text(stringResource(R.string.playlist_search_catalog)) },
                    singleLine = true,
                    trailingIcon = if (searchQuery.isNotEmpty()) {
                        {
                            IconButton(
                                onClick = { searchQuery = "" },
                                modifier = Modifier.size(48.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Close,
                                    contentDescription = stringResource(R.string.playlist_clear_search)
                                )
                            }
                        }
                    } else null,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(modifier = Modifier.height(12.dp))
                if (filteredSongs.isEmpty()) {
                    Text(
                        text = if (catalogSongs.isEmpty()) {
                            stringResource(R.string.playlist_no_catalog_songs)
                        } else {
                            stringResource(R.string.playlist_no_matching_songs)
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(vertical = 16.dp)
                    )
                } else {
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 320.dp)
                    ) {
                        items(filteredSongs, key = { it.id }) { song ->
                            val isAlreadyAdded = song.id in existingSongIds
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .defaultMinSize(minHeight = 48.dp)
                                    .clickable { onAddSong(song.id) }
                                    .padding(vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                AsyncImage(
                                    model = song.coverUrl,
                                    contentDescription = song.title,
                                    modifier = Modifier
                                        .size(40.dp)
                                        .clip(RoundedCornerShape(6.dp)),
                                    contentScale = ContentScale.Crop
                                )
                                Spacer(modifier = Modifier.width(12.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = song.title,
                                        style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                                        color = MaterialTheme.colorScheme.onSurface,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = "${song.artist} • ${song.durationFormatted}",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                if (isAlreadyAdded) {
                                    Icon(
                                        imageVector = Icons.Default.Check,
                                        contentDescription = stringResource(R.string.playlist_already_in),
                                        tint = NeonViolet,
                                        modifier = Modifier.size(20.dp)
                                    )
                                } else {
                                    Icon(
                                        imageVector = Icons.Default.Add,
                                        contentDescription = stringResource(R.string.playlist_add_song_cd, song.title),
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.size(20.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            OutlinedButton(onClick = onDismiss) {
                Text(stringResource(R.string.done))
            }
        }
    )
}
