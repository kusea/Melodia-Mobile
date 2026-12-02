package com.melodia.app.presentation.player

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.melodia.app.R
import com.melodia.app.domain.model.LyricLine
import com.melodia.app.domain.model.Song
import com.melodia.app.presentation.theme.CyanAccent
import com.melodia.app.presentation.theme.DarkBackground
import com.melodia.app.presentation.theme.NeonViolet

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LyricsSheet(
    song: Song?,
    currentPositionMs: Long,
    onDismiss: () -> Unit,
    onSeekToLine: (Long) -> Unit = {}
) {
    if (song == null) return

    val parsedLyrics = remember(song.lyrics) {
        parseLyrics(song.lyrics ?: "")
    }
    val lyricsList = parsedLyrics.lines

    val activeIndex = remember(currentPositionMs, parsedLyrics) {
        if (!parsedLyrics.isSynced) -1
        else lyricsList.indexOfLast { currentPositionMs >= it.timestampMs }
    }

    val listState = rememberLazyListState()

    LaunchedEffect(activeIndex) {
        if (activeIndex >= 0) {
            listState.animateScrollToItem(activeIndex)
        }
    }

    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.background
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 24.dp)
        ) {
            // Header
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.lyrics_synced_tag),
                        style = MaterialTheme.typography.labelSmall.copy(
                            letterSpacing = 1.2.sp,
                            fontWeight = FontWeight.Bold,
                            color = CyanAccent
                        )
                    )
                    Text(
                        text = song.title,
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = "${song.artist} • ${song.album}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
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

            Spacer(modifier = Modifier.height(20.dp))

            // Lyrics List
            LazyColumn(
                state = listState,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
            ) {
                if (lyricsList.isEmpty()) {
                    item {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 48.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = stringResource(R.string.player_no_lyrics),
                                style = MaterialTheme.typography.bodyLarge,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                textAlign = TextAlign.Center
                            )
                        }
                    }
                } else {
                    itemsIndexed(lyricsList) { index, line ->
                        val isActive = parsedLyrics.isSynced && index == activeIndex
                        val isPast = parsedLyrics.isSynced && index < activeIndex

                        val textColor = when {
                            !parsedLyrics.isSynced -> MaterialTheme.colorScheme.onSurface
                            isActive -> MaterialTheme.colorScheme.onSurface
                            isPast -> MaterialTheme.colorScheme.onSurfaceVariant
                            else -> MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f)
                        }

                        val fontSize = if (isActive) 24.sp else 18.sp
                        val fontWeight = if (isActive) FontWeight.ExtraBold else FontWeight.Medium
                        val seekTargetMs = resolveSeekPositionMs(parsedLyrics, index)
                        val seekActionLabel = stringResource(R.string.lyrics_seek_action)

                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .defaultMinSize(minHeight = 48.dp)
                                .then(
                                    if (seekTargetMs != null) {
                                        Modifier.clickable(onClickLabel = seekActionLabel) {
                                            onSeekToLine(seekTargetMs)
                                        }
                                    } else {
                                        Modifier
                                    }
                                )
                                .padding(vertical = 14.dp)
                        ) {
                            if (isActive) {
                                Text(
                                    text = stringResource(R.string.now_singing),
                                    color = CyanAccent,
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.Bold,
                                    letterSpacing = 1.sp,
                                    modifier = Modifier
                                        .background(CyanAccent.copy(alpha = 0.15f), RoundedCornerShape(4.dp))
                                        .padding(horizontal = 6.dp, vertical = 2.dp)
                                )
                                Spacer(modifier = Modifier.height(4.dp))
                            }

                            Text(
                                text = line.text,
                                color = textColor,
                                fontSize = fontSize,
                                fontWeight = fontWeight,
                                lineHeight = if (isActive) 32.sp else 24.sp
                            )
                        }
                    }
                }

                item {
                    Spacer(modifier = Modifier.height(32.dp))
                    Text(
                        text = if (parsedLyrics.isSynced) {
                            "${stringResource(R.string.lyrics_tap_hint)}\n${song.artist} • ${song.title}"
                        } else {
                            "${song.artist} • ${song.title}"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.fillMaxWidth().padding(bottom = 32.dp)
                    )
                }
            }
        }
    }
}

internal data class ParsedLyrics(
    val lines: List<LyricLine>,
    val isSynced: Boolean
)

internal fun resolveSeekPositionMs(parsed: ParsedLyrics, index: Int): Long? {
    if (!parsed.isSynced) return null
    return parsed.lines.getOrNull(index)?.timestampMs
}

internal data class LyricsPreview(
    val primaryLine: String,
    val secondaryLine: String?,
    val isCurrentLineActive: Boolean
)

internal fun buildLyricsPreview(parsed: ParsedLyrics, positionMs: Long): LyricsPreview? {
    if (parsed.lines.isEmpty()) return null
    if (!parsed.isSynced) {
        return LyricsPreview(
            primaryLine = parsed.lines[0].text,
            secondaryLine = parsed.lines.getOrNull(1)?.text,
            isCurrentLineActive = false
        )
    }

    val activeIndex = parsed.lines.indexOfLast { positionMs >= it.timestampMs }
    return if (activeIndex >= 0) {
        LyricsPreview(
            primaryLine = parsed.lines[activeIndex].text,
            secondaryLine = parsed.lines.getOrNull(activeIndex + 1)?.text,
            isCurrentLineActive = true
        )
    } else {
        LyricsPreview(
            primaryLine = parsed.lines[0].text,
            secondaryLine = parsed.lines.getOrNull(1)?.text,
            isCurrentLineActive = false
        )
    }
}

private val LRC_TAG_PATTERN = Regex("""\[(\d{1,3}):(\d{2})(?:[.:](\d{1,3}))?]""")
private val LRC_META_TAG_PATTERN = Regex("""^\[[a-zA-Z]+:.*]$""")

internal fun parseLrc(lrcText: String): List<LyricLine> = parseLyrics(lrcText).lines

internal fun parseLyrics(lrcText: String): ParsedLyrics {
    if (lrcText.isBlank()) return ParsedLyrics(emptyList(), isSynced = false)

    val normalized = lrcText.replace("\\r\\n", "\n").replace("\\n", "\n")
    val syncedLines = mutableListOf<LyricLine>()

    normalized.lines().forEach { rawLine ->
        val line = rawLine.trim()
        if (line.isEmpty()) return@forEach

        val matches = LRC_TAG_PATTERN.findAll(line).toList()
        if (matches.isNotEmpty()) {
            val text = line.substring(matches.last().range.last + 1).trim()
            if (text.isNotBlank()) {
                matches.forEach { match ->
                    val min = match.groupValues[1].toLongOrNull() ?: 0L
                    val sec = match.groupValues[2].toLongOrNull() ?: 0L
                    val fracStr = match.groupValues[3]
                    val ms = if (fracStr.isEmpty()) 0L else fracStr.padEnd(3, '0').take(3).toLongOrNull() ?: 0L
                    val timestamp = (min * 60 + sec) * 1000 + ms
                    syncedLines.add(LyricLine(timestamp, text))
                }
            }
        }
    }

    if (syncedLines.isNotEmpty()) {
        return ParsedLyrics(syncedLines.sortedBy { it.timestampMs }, isSynced = true)
    }

    val plainLines = normalized.lines()
        .map { it.trim() }
        .filter { it.isNotEmpty() && !LRC_META_TAG_PATTERN.matches(it) }
        .map { LyricLine(0L, it) }

    return ParsedLyrics(plainLines, isSynced = false)
}
