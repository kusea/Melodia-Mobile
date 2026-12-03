package com.melodia.app.presentation.home

import com.melodia.app.R
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.Instant

class TimeGreetingResolverTest {

    @Test
    fun localHourFromUtc_appliesPositiveAndNegativeGmtOffsets() {
        // 2026-12-03T01:30:00Z
        val utcMs = Instant.parse("2026-12-03T01:30:00Z").toEpochMilli()

        // GMT+0 -> 01:30
        assertEquals(1, TimeGreetingResolver.localHourFromUtc(utcMs, 0))
        // GMT+7 -> 08:30
        assertEquals(8, TimeGreetingResolver.localHourFromUtc(utcMs, 7 * 3_600_000))
        // GMT-5 -> 20:30 previous day
        assertEquals(20, TimeGreetingResolver.localHourFromUtc(utcMs, -5 * 3_600_000))
    }

    @Test
    fun resolvePeriod_coversAllTimeOfDayBuckets() {
        val gmtPlus7 = 7 * 3_600_000

        // 08:00 GMT+7 -> 01:00 UTC (Morning)
        val morningUtc = Instant.parse("2026-12-03T01:00:00Z").toEpochMilli()
        assertEquals(GreetingPeriod.MORNING, TimeGreetingResolver.resolvePeriod(morningUtc, gmtPlus7))
        assertEquals(R.string.good_morning, TimeGreetingResolver.greetingStringRes(morningUtc, gmtPlus7))

        // 14:00 GMT+7 -> 07:00 UTC (Afternoon)
        val afternoonUtc = Instant.parse("2026-12-03T07:00:00Z").toEpochMilli()
        assertEquals(GreetingPeriod.AFTERNOON, TimeGreetingResolver.resolvePeriod(afternoonUtc, gmtPlus7))
        assertEquals(R.string.good_afternoon, TimeGreetingResolver.greetingStringRes(afternoonUtc, gmtPlus7))

        // 22:05 GMT+7 -> 15:05 UTC (Evening)
        val eveningUtc = Instant.parse("2026-12-03T15:05:00Z").toEpochMilli()
        assertEquals(GreetingPeriod.EVENING, TimeGreetingResolver.resolvePeriod(eveningUtc, gmtPlus7))
        assertEquals(R.string.good_evening, TimeGreetingResolver.greetingStringRes(eveningUtc, gmtPlus7))

        // 02:00 GMT+7 -> 19:00 UTC previous day (Night)
        val nightUtc = Instant.parse("2026-12-02T19:00:00Z").toEpochMilli()
        assertEquals(GreetingPeriod.NIGHT, TimeGreetingResolver.resolvePeriod(nightUtc, gmtPlus7))
        assertEquals(R.string.good_night, TimeGreetingResolver.greetingStringRes(nightUtc, gmtPlus7))
    }
}
