package com.melodia.app.presentation.library

import com.melodia.app.domain.model.HistoryEntry
import com.melodia.app.domain.model.Song
import java.time.LocalDateTime
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class HistoryGrouperTest {

    private val zoneId: ZoneId = ZoneId.of("Asia/Ho_Chi_Minh")

    private fun song(id: String, title: String = "Song $id") = Song(
        id = id,
        title = title,
        artist = "Artist",
        artistId = "a_01",
        album = "Album",
        albumId = "al_01",
        durationSec = 180,
        audioUrl = "https://res.cloudinary.com/demo/video/upload/$id.mp3",
        coverUrl = ""
    )

    private fun epochMs(year: Int, month: Int, day: Int, hour: Int, minute: Int): Long =
        LocalDateTime.of(year, month, day, hour, minute)
            .atZone(zoneId)
            .toInstant()
            .toEpochMilli()

    @Test
    fun groupByDay_groupsTodayYesterdayAndDate_andDeduplicatesSameSongPerDay() {
        val nowMs = epochMs(2026, 12, 2, 18, 0)
        val s1 = song("s_01", "Midnight Echoes")
        val s2 = song("s_02", "Solar Flares")
        val s3 = song("s_03", "Deep Horizon")

        val tToday10 = epochMs(2026, 12, 2, 10, 0)
        val tToday12 = epochMs(2026, 12, 2, 12, 0)
        val tToday14 = epochMs(2026, 12, 2, 14, 0)
        val tYesterday20 = epochMs(2026, 12, 1, 20, 0)
        val tOlder09 = epochMs(2026, 11, 25, 9, 30)

        val entries = listOf(
            HistoryEntry(s1, tToday10),
            HistoryEntry(s1, tToday14),
            HistoryEntry(s2, tToday12),
            HistoryEntry(s1, tYesterday20),
            HistoryEntry(s3, tOlder09)
        )

        val groups = HistoryGrouper.groupByDay(entries, nowEpochMs = nowMs, zoneId = zoneId)

        assertEquals(3, groups.size)

        assertEquals("Today", groups[0].label)
        assertEquals(
            listOf(HistoryEntry(s1, tToday14), HistoryEntry(s2, tToday12)),
            groups[0].entries
        )

        assertEquals("Yesterday", groups[1].label)
        assertEquals(
            listOf(HistoryEntry(s1, tYesterday20)),
            groups[1].entries
        )

        assertEquals("25/11/2026", groups[2].label)
        assertEquals(
            listOf(HistoryEntry(s3, tOlder09)),
            groups[2].entries
        )
    }

    @Test
    fun groupByDay_emptyInput_returnsEmptyList() {
        val nowMs = epochMs(2026, 12, 2, 18, 0)
        val groups = HistoryGrouper.groupByDay(emptyList(), nowEpochMs = nowMs, zoneId = zoneId)
        assertTrue(groups.isEmpty())
    }

    @Test
    fun formatTime_formatsEpochMsAs24HourHHmm() {
        val ms = epochMs(2026, 12, 2, 9, 5)
        assertEquals("09:05", HistoryGrouper.formatTime(ms, zoneId))
    }
}
