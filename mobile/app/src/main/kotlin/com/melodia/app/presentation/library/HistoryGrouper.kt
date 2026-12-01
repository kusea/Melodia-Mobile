package com.melodia.app.presentation.library

import com.melodia.app.domain.model.HistoryEntry
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

data class HistoryDayGroup(
    val label: String,
    val entries: List<HistoryEntry>
)

object HistoryGrouper {
    private val dateFormatter: DateTimeFormatter = DateTimeFormatter.ofPattern("dd/MM/yyyy")
    private val timeFormatter: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm")

    fun groupByDay(
        entries: List<HistoryEntry>,
        nowEpochMs: Long = System.currentTimeMillis(),
        zoneId: ZoneId = ZoneId.systemDefault()
    ): List<HistoryDayGroup> {
        if (entries.isEmpty()) return emptyList()

        val today = Instant.ofEpochMilli(nowEpochMs).atZone(zoneId).toLocalDate()
        val yesterday = today.minusDays(1)

        return entries
            .sortedByDescending { it.playedAtEpochMs }
            .groupBy { entry ->
                Instant.ofEpochMilli(entry.playedAtEpochMs).atZone(zoneId).toLocalDate()
            }
            .entries
            .sortedByDescending { it.key }
            .map { (date, dayEntries) ->
                val label = when (date) {
                    today -> "Today"
                    yesterday -> "Yesterday"
                    else -> date.format(dateFormatter)
                }
                HistoryDayGroup(
                    label = label,
                    entries = dayEntries.distinctBy { it.song.id }
                )
            }
    }

    fun formatTime(
        epochMs: Long,
        zoneId: ZoneId = ZoneId.systemDefault()
    ): String = Instant.ofEpochMilli(epochMs).atZone(zoneId).format(timeFormatter)
}
