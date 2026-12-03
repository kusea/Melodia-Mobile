package com.melodia.app.presentation.home

import androidx.annotation.StringRes
import com.melodia.app.R
import java.time.Instant
import java.time.ZoneOffset
import java.util.TimeZone

enum class GreetingPeriod {
    MORNING,
    AFTERNOON,
    EVENING,
    NIGHT
}

/**
 * Resolves the Home screen greeting from the device's UTC epoch clock and active
 * GMT/UTC offset so time-of-day transitions track the device's configured timezone.
 */
object TimeGreetingResolver {

    fun localHourFromUtc(
        utcMillis: Long = System.currentTimeMillis(),
        gmtOffsetMs: Int = TimeZone.getDefault().getOffset(utcMillis)
    ): Int {
        val offsetSeconds = (gmtOffsetMs / 1000).coerceIn(-64800, 64800)
        return Instant.ofEpochMilli(utcMillis)
            .atOffset(ZoneOffset.ofTotalSeconds(offsetSeconds))
            .hour
    }

    fun resolvePeriod(
        utcMillis: Long = System.currentTimeMillis(),
        gmtOffsetMs: Int = TimeZone.getDefault().getOffset(utcMillis)
    ): GreetingPeriod {
        val hour = localHourFromUtc(utcMillis, gmtOffsetMs)
        return when (hour) {
            in 5..11 -> GreetingPeriod.MORNING
            in 12..17 -> GreetingPeriod.AFTERNOON
            in 18..22 -> GreetingPeriod.EVENING
            else -> GreetingPeriod.NIGHT
        }
    }

    @StringRes
    fun greetingStringRes(
        utcMillis: Long = System.currentTimeMillis(),
        gmtOffsetMs: Int = TimeZone.getDefault().getOffset(utcMillis)
    ): Int = when (resolvePeriod(utcMillis, gmtOffsetMs)) {
        GreetingPeriod.MORNING -> R.string.good_morning
        GreetingPeriod.AFTERNOON -> R.string.good_afternoon
        GreetingPeriod.EVENING -> R.string.good_evening
        GreetingPeriod.NIGHT -> R.string.good_night
    }
}
