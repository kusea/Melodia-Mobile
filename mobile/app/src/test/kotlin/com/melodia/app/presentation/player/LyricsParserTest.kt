package com.melodia.app.presentation.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LyricsParserTest {

    @Test
    fun parseLyrics_supportsThreeDigitMillisecondsAndStandardTwoDigits() {
        val raw = """
            [00:00.000] 音乐设计/监制 : MSR Studio
            [00:00.559] 作曲 Composer : 何美臻 (Min He)/Shengyuan Li
            [00:04.474]In the silence
            [01:02.26]Two-digit centiseconds
            [02:05]No fraction
        """.trimIndent()

        val parsed = parseLyrics(raw)

        assertTrue(parsed.isSynced)
        assertEquals(5, parsed.lines.size)
        assertEquals(0L, parsed.lines[0].timestampMs)
        assertEquals("音乐设计/监制 : MSR Studio", parsed.lines[0].text)
        assertEquals(559L, parsed.lines[1].timestampMs)
        assertEquals(4474L, parsed.lines[2].timestampMs)
        assertEquals("In the silence", parsed.lines[2].text)
        assertEquals(62260L, parsed.lines[3].timestampMs)
        assertEquals(125000L, parsed.lines[4].timestampMs)
    }

    @Test
    fun parseLyrics_supportsEscapedNewlinesAndPlainTextFallback() {
        val syncedEscaped = "[00:01.250]Line one\\n[00:03.500]Line two"
        val parsedSynced = parseLyrics(syncedEscaped)
        assertTrue(parsedSynced.isSynced)
        assertEquals(listOf("Line one", "Line two"), parsedSynced.lines.map { it.text })

        val plainText = "First plain line\nSecond plain line"
        val parsedPlain = parseLyrics(plainText)
        assertFalse(parsedPlain.isSynced)
        assertEquals(listOf("First plain line", "Second plain line"), parsedPlain.lines.map { it.text })
    }

    @Test
    fun buildLyricsPreview_tracksCurrentAndNextLineByPlaybackPosition() {
        val parsed = parseLyrics(
            """
            [00:04.474]In the silence
            [00:07.208]That all covers
            [00:08.674]They whisper
            """.trimIndent()
        )

        val beforeFirst = buildLyricsPreview(parsed, 1000L)
        assertEquals("In the silence", beforeFirst?.primaryLine)
        assertEquals("That all covers", beforeFirst?.secondaryLine)
        assertFalse(beforeFirst?.isCurrentLineActive ?: true)

        val atSecondLine = buildLyricsPreview(parsed, 7500L)
        assertEquals("That all covers", atSecondLine?.primaryLine)
        assertEquals("They whisper", atSecondLine?.secondaryLine)
        assertTrue(atSecondLine?.isCurrentLineActive ?: false)

        val atLastLine = buildLyricsPreview(parsed, 12000L)
        assertEquals("They whisper", atLastLine?.primaryLine)
        assertEquals(null, atLastLine?.secondaryLine)
        assertTrue(atLastLine?.isCurrentLineActive ?: false)
    }

    @Test
    fun resolveSeekPositionMs_returnsTimestampForSyncedLines_andNullForUnsyncedOrOutOfRange() {
        val synced = parseLyrics("[00:04.474]In the silence\n[00:07.208]That all covers")
        assertEquals(4474L, resolveSeekPositionMs(synced, 0))
        assertEquals(7208L, resolveSeekPositionMs(synced, 1))
        assertEquals(null, resolveSeekPositionMs(synced, 2))
        assertEquals(null, resolveSeekPositionMs(synced, -1))

        val plain = parseLyrics("Line one\nLine two")
        assertEquals(null, resolveSeekPositionMs(plain, 0))
    }
}
