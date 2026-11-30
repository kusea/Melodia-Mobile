package com.melodia.app.data.remote.firebase

import java.time.Instant
import java.time.ZoneOffset
import java.util.Locale
import kotlin.math.roundToLong

data class NextMonthlyListenerState(
    val count: Long,
    val formattedLabel: String,
    val month: String
)

object MonthlyListenersFormatter {

    fun currentUtcYearMonth(nowMs: Long = System.currentTimeMillis()): String {
        val utcDate = Instant.ofEpochMilli(nowMs).atZone(ZoneOffset.UTC)
        return String.format(Locale.US, "%04d-%02d", utcDate.year, utcDate.monthValue)
    }

    fun parse(raw: String?): Long {
        val cleaned = raw.orEmpty().trim().replace(",", "").uppercase(Locale.US)
        if (cleaned.isBlank()) return 0L
        val multiplier = when {
            cleaned.endsWith("B") -> 1_000_000_000.0
            cleaned.endsWith("M") -> 1_000_000.0
            cleaned.endsWith("K") -> 1_000.0
            else -> 1.0
        }
        val numberPart = if (multiplier > 1.0) cleaned.dropLast(1).trim() else cleaned
        val parsed = numberPart.toDoubleOrNull() ?: return 0L
        if (parsed <= 0.0) return 0L
        return (parsed * multiplier).roundToLong().coerceAtLeast(0L)
    }

    fun format(count: Long): String {
        if (count <= 0L) return "0"
        if (count < 1_000L) return count.toString()
        val (divisor, suffix) = when {
            count >= 1_000_000_000L -> 1_000_000_000.0 to "B"
            count >= 1_000_000L -> 1_000_000.0 to "M"
            else -> 1_000.0 to "K"
        }
        val tenths = ((count / divisor) * 10.0).roundToLong()
        val whole = tenths / 10L
        val frac = tenths % 10L
        return if (frac == 0L) "${whole}$suffix" else "${whole}.${frac}$suffix"
    }

    fun computeNextState(
        storedLabel: String?,
        storedCount: Long?,
        storedMonth: String?,
        currentMonth: String
    ): NextMonthlyListenerState {
        val baseCount = when {
            storedMonth.isNullOrBlank() -> parse(storedLabel)
            storedMonth == currentMonth -> (storedCount ?: parse(storedLabel)).coerceAtLeast(0L)
            else -> 0L
        }
        val nextCount = baseCount + 1L
        return NextMonthlyListenerState(
            count = nextCount,
            formattedLabel = format(nextCount),
            month = currentMonth
        )
    }
}
