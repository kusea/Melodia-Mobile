package com.melodia.app.presentation.player

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DragHandle
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import coil.compose.AsyncImage
import com.melodia.app.R
import com.melodia.app.domain.model.Song
import com.melodia.app.presentation.theme.HiResGold
import com.melodia.app.presentation.theme.NeonViolet
import kotlinx.coroutines.delay

private data class ReorderableQueueItem(
    val instanceId: Long,
    val song: Song
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun QueueSheet(
    currentSong: Song?,
    queue: List<Song>,
    onDismiss: () -> Unit,
    onSongClick: (Song) -> Unit,
    onRemoveFromQueue: (Int) -> Unit,
    onClearQueue: () -> Unit,
    onShuffleRemaining: () -> Unit,
    onReorderQueue: (Int, Int) -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val density = LocalDensity.current
    val defaultRowHeightPx = remember(density) { with(density) { 64.dp.toPx() } }
    val rowHeights = remember { mutableStateMapOf<Long, Float>() }
    var nextInstanceId by remember { mutableLongStateOf(0L) }
    var localQueue by remember {
        mutableStateOf(
            queue.map { song ->
                ReorderableQueueItem(instanceId = nextInstanceId++, song = song)
            }
        )
    }
    var draggedInstanceId by remember { mutableStateOf<Long?>(null) }
    var initialDragIndex by remember { mutableIntStateOf(-1) }
    var activeDragIndex by remember { mutableIntStateOf(-1) }
    var dragOffsetY by remember { mutableFloatStateOf(0f) }
    var pendingExpectedSongIds by remember { mutableStateOf<List<String>?>(null) }
    var preCommitSongIds by remember { mutableStateOf<List<String>?>(null) }

    LaunchedEffect(queue, draggedInstanceId) {
        if (draggedInstanceId != null) return@LaunchedEffect
        val incomingIds = queue.map { it.id }
        val expected = pendingExpectedSongIds
        if (expected != null) {
            when (incomingIds) {
                expected -> {
                    pendingExpectedSongIds = null
                    preCommitSongIds = null
                    localQueue = localQueue.zip(queue).map { (item, song) ->
                        item.copy(song = song)
                    }
                }
                preCommitSongIds -> {
                    // Wait briefly for queue state update after commit.
                }
                else -> {
                    pendingExpectedSongIds = null
                    preCommitSongIds = null
                    localQueue = queue.map { song ->
                        ReorderableQueueItem(instanceId = nextInstanceId++, song = song)
                    }
                }
            }
        } else if (localQueue.map { it.song.id } != incomingIds) {
            localQueue = queue.map { song ->
                ReorderableQueueItem(instanceId = nextInstanceId++, song = song)
            }
        } else if (localQueue.map { it.song } != queue) {
            localQueue = localQueue.zip(queue).map { (item, song) ->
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
                localQueue = queue.map { song ->
                    ReorderableQueueItem(instanceId = nextInstanceId++, song = song)
                }
            }
        }
    }

    val currentQueue by rememberUpdatedState(queue)

    val moveQueueItemByInstanceId: (Long, Int) -> Unit = { instanceId, delta ->
        val fromIndex = localQueue.indexOfFirst { it.instanceId == instanceId }
        val toIndex = fromIndex + delta
        if (fromIndex in localQueue.indices &&
            toIndex in localQueue.indices &&
            fromIndex != toIndex
        ) {
            val mutable = localQueue.toMutableList()
            val moved = mutable.removeAt(fromIndex)
            mutable.add(toIndex, moved)
            preCommitSongIds = currentQueue.map { it.id }
            pendingExpectedSongIds = mutable.map { it.song.id }
            localQueue = mutable
            onReorderQueue(fromIndex, toIndex)
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surface
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 20.dp)
        ) {
            // Header
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column {
                    Text(
                        text = stringResource(R.string.queue_title),
                        style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = stringResource(R.string.tracks_count_short, queue.size),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                Row(verticalAlignment = Alignment.CenterVertically) {
                    TextButton(onClick = onClearQueue) {
                        Text(
                            text = stringResource(R.string.clear_queue),
                            color = NeonViolet,
                            fontWeight = FontWeight.Bold
                        )
                    }
                    IconButton(onClick = onDismiss) {
                        Icon(
                            imageVector = Icons.Default.Close,
                            contentDescription = stringResource(R.string.close),
                            tint = MaterialTheme.colorScheme.onSurface
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(16.dp))

            // Now Playing Track Card
            if (currentSong != null) {
                Text(
                    text = stringResource(R.string.now_playing).uppercase(),
                    style = MaterialTheme.typography.labelSmall.copy(
                        letterSpacing = 1.2.sp,
                        fontWeight = FontWeight.Bold,
                        color = NeonViolet
                    )
                )
                Spacer(modifier = Modifier.height(8.dp))
                Card(
                    shape = RoundedCornerShape(12.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        AsyncImage(
                            model = currentSong.coverUrl,
                            contentDescription = currentSong.title,
                            modifier = Modifier
                                .size(48.dp)
                                .clip(RoundedCornerShape(8.dp)),
                            contentScale = ContentScale.Crop
                        )
                        Spacer(modifier = Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = currentSong.title,
                                style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Bold),
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = currentSong.artist,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Text(
                            text = if (currentSong.isLossless) {
                                stringResource(R.string.lossless)
                            } else {
                                "${currentSong.bitrateKbps} kbps"
                            },
                            color = HiResGold,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier
                                .background(HiResGold.copy(alpha = 0.15f), RoundedCornerShape(4.dp))
                                .padding(horizontal = 6.dp, vertical = 2.dp)
                        )
                    }
                }
                Spacer(modifier = Modifier.height(20.dp))
            }

            // Up Next
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = stringResource(R.string.up_next),
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                    color = MaterialTheme.colorScheme.onSurface
                )
                IconButton(onClick = onShuffleRemaining) {
                    Icon(
                        imageVector = Icons.Default.Shuffle,
                        contentDescription = stringResource(R.string.queue_shuffle),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            Spacer(modifier = Modifier.height(8.dp))

            // Queue List
            LazyColumn(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
            ) {
                itemsIndexed(
                    items = localQueue,
                    key = { _, item -> item.instanceId }
                ) { index, item ->
                    val song = item.song
                    val isDragging = draggedInstanceId == item.instanceId
                    val rowBackground = if (isDragging) {
                        MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.75f)
                    } else {
                        Color.Transparent
                    }

                    val moveUpLabel = stringResource(R.string.queue_move_up)
                    val moveDownLabel = stringResource(R.string.queue_move_down)

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .zIndex(if (isDragging) 1f else 0f)
                            .graphicsLayer {
                                translationY = if (isDragging) dragOffsetY else 0f
                                shadowElevation = if (isDragging) 8f else 0f
                            }
                            .clip(RoundedCornerShape(8.dp))
                            .background(rowBackground)
                            .onSizeChanged { size ->
                                if (size.height > 0) {
                                    rowHeights[item.instanceId] = size.height.toFloat()
                                }
                            }
                            .semantics {
                                val actions = mutableListOf<CustomAccessibilityAction>()
                                if (index > 0) {
                                    actions.add(
                                        CustomAccessibilityAction(moveUpLabel) {
                                            moveQueueItemByInstanceId(item.instanceId, -1)
                                            true
                                        }
                                    )
                                }
                                if (index < localQueue.lastIndex) {
                                    actions.add(
                                        CustomAccessibilityAction(moveDownLabel) {
                                            moveQueueItemByInstanceId(item.instanceId, 1)
                                            true
                                        }
                                    )
                                }
                                customActions = actions
                            }
                            .clickable {
                                if (draggedInstanceId == null) {
                                    onSongClick(song)
                                }
                            }
                            .padding(vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "${index + 1}",
                            style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Bold),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.width(24.dp)
                        )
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
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        IconButton(
                            onClick = {
                                if (draggedInstanceId == null) {
                                    onRemoveFromQueue(index)
                                }
                            },
                            modifier = Modifier.size(48.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Close,
                                contentDescription = stringResource(R.string.queue_remove_item, song.title),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                        Box(
                            modifier = Modifier
                                .size(48.dp)
                                .pointerInput(item.instanceId) {
                                    detectVerticalDragGestures(
                                        onDragStart = {
                                            if (draggedInstanceId != null) return@detectVerticalDragGestures
                                            val startIdx = localQueue.indexOfFirst {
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
                                            var workingList = localQueue
                                            var currentIdx = activeDragIndex
                                            var changed = false
                                            while (currentIdx in workingList.indices) {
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
                                                localQueue = workingList
                                                activeDragIndex = currentIdx
                                            }
                                        },
                                        onDragEnd = {
                                            if (draggedInstanceId == item.instanceId) {
                                                val fromIdx = initialDragIndex
                                                val toIdx = activeDragIndex
                                                draggedInstanceId = null
                                                initialDragIndex = -1
                                                activeDragIndex = -1
                                                dragOffsetY = 0f
                                                val latestQueue = currentQueue
                                                if (fromIdx in latestQueue.indices &&
                                                    toIdx in latestQueue.indices &&
                                                    fromIdx != toIdx &&
                                                    latestQueue[fromIdx].id == item.song.id
                                                ) {
                                                    preCommitSongIds = latestQueue.map { it.id }
                                                    pendingExpectedSongIds = localQueue.map { it.song.id }
                                                    onReorderQueue(fromIdx, toIdx)
                                                } else if (localQueue.map { it.song.id } != latestQueue.map { it.id }) {
                                                    localQueue = latestQueue.map { s ->
                                                        ReorderableQueueItem(instanceId = nextInstanceId++, song = s)
                                                    }
                                                }
                                            }
                                        },
                                        onDragCancel = {
                                            if (draggedInstanceId == item.instanceId) {
                                                draggedInstanceId = null
                                                initialDragIndex = -1
                                                activeDragIndex = -1
                                                dragOffsetY = 0f
                                                val latestQueue = currentQueue
                                                if (localQueue.map { it.song.id } != latestQueue.map { it.id }) {
                                                    localQueue = latestQueue.map { s ->
                                                        ReorderableQueueItem(instanceId = nextInstanceId++, song = s)
                                                    }
                                                }
                                            }
                                        }
                                    )
                                },
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Default.DragHandle,
                                contentDescription = stringResource(R.string.queue_reorder_item, song.title),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}
