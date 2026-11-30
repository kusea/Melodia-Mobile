package com.melodia.app.data.remote.firebase

import org.junit.Assert.assertEquals
import org.junit.Test

class MonthlyListenersFormatterTest {

    @Test
    fun parse_handlesPlainAndCompactFormats() {
        assertEquals(0L, MonthlyListenersFormatter.parse(""))
        assertEquals(0L, MonthlyListenersFormatter.parse("0"))
        assertEquals(42L, MonthlyListenersFormatter.parse("42"))
        assertEquals(1_234L, MonthlyListenersFormatter.parse("1,234"))
        assertEquals(1_200L, MonthlyListenersFormatter.parse("1.2K"))
        assertEquals(845_000L, MonthlyListenersFormatter.parse("845k"))
        assertEquals(1_200_000L, MonthlyListenersFormatter.parse("1.2M"))
        assertEquals(0L, MonthlyListenersFormatter.parse("invalid"))
    }

    @Test
    fun format_formatsSmallAndCompactNumbers() {
        assertEquals("0", MonthlyListenersFormatter.format(0L))
        assertEquals("1", MonthlyListenersFormatter.format(1L))
        assertEquals("999", MonthlyListenersFormatter.format(999L))
        assertEquals("1K", MonthlyListenersFormatter.format(1_000L))
        assertEquals("1.2K", MonthlyListenersFormatter.format(1_200L))
        assertEquals("845K", MonthlyListenersFormatter.format(845_000L))
        assertEquals("1M", MonthlyListenersFormatter.format(1_000_000L))
        assertEquals("1.2M", MonthlyListenersFormatter.format(1_200_000L))
    }

    @Test
    fun computeNextState_incrementsWithinMonthAndResetsOnNewMonth() {
        val firstEver = MonthlyListenersFormatter.computeNextState(
            storedLabel = "0",
            storedCount = null,
            storedMonth = null,
            currentMonth = "2026-11"
        )
        assertEquals(1L, firstEver.count)
        assertEquals("1", firstEver.formattedLabel)
        assertEquals("2026-11", firstEver.month)

        val crossThousand = MonthlyListenersFormatter.computeNextState(
            storedLabel = "999",
            storedCount = 999L,
            storedMonth = "2026-11",
            currentMonth = "2026-11"
        )
        assertEquals(1_000L, crossThousand.count)
        assertEquals("1K", crossThousand.formattedLabel)

        val rolledOver = MonthlyListenersFormatter.computeNextState(
            storedLabel = "500",
            storedCount = 500L,
            storedMonth = "2026-10",
            currentMonth = "2026-11"
        )
        assertEquals(1L, rolledOver.count)
        assertEquals("1", rolledOver.formattedLabel)
        assertEquals("2026-11", rolledOver.month)
    }
}
