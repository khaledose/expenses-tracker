package com.expensetracker.domain.dashboard

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import java.time.temporal.TemporalAdjusters

/**
 * Dashboard date choices. This deliberately differs from the transaction
 * feed's presets: the dashboard also offers "Last month", and "This month"
 * ends today so the summary band never claims a future range.
 */
enum class DashboardRangePreset {
    THIS_MONTH,
    LAST_MONTH,
    LAST_30_DAYS,
    THIS_YEAR,
    ALL_TIME,
    CUSTOM,
}

/** Bank-local calendar shared by every dashboard window. */
object DashboardCalendar {

    val BANK_ZONE: ZoneId = ZoneId.of("Africa/Cairo")

    /** First instant of [date] in Cairo, inclusive. */
    fun startOfDay(date: LocalDate): Instant = date.atStartOfDay(BANK_ZONE).toInstant()
}

/**
 * An inclusive, bank-local date range. Null means "unbounded" on that side, so
 * [ALL_TIME] is both values null. SQL always receives a half-open instant
 * window: `[startOfDay(from), startOfDay(toInclusive + 1))`.
 */
data class DashboardDateRange(
    val from: LocalDate?,
    val toInclusive: LocalDate?,
) {
    val isAllTime: Boolean get() = from == null && toInclusive == null

    val startInstant: Instant? get() = from?.let(DashboardCalendar::startOfDay)

    val endExclusiveInstant: Instant?
        get() = toInclusive?.plusDays(1)?.let(DashboardCalendar::startOfDay)

    /** Number of inclusive days, or null when either side is unbounded. */
    val dayCount: Long?
        get() = if (from != null && toInclusive != null) {
            ChronoUnit.DAYS.between(from, toInclusive) + 1
        } else {
            null
        }

    companion object {
        val ALL_TIME: DashboardDateRange = DashboardDateRange(null, null)
    }
}

/**
 * Pure preset resolution. [today] is supplied by the ViewModel from
 * `BillingClock`, so month/year/leap boundaries are testable without a clock.
 */
object DashboardRanges {

    fun resolve(
        preset: DashboardRangePreset,
        today: LocalDate,
        custom: DashboardDateRange = DashboardDateRange.ALL_TIME,
    ): DashboardDateRange = when (preset) {
        DashboardRangePreset.THIS_MONTH -> DashboardDateRange(
            from = today.withDayOfMonth(1),
            toInclusive = today,
        )

        DashboardRangePreset.LAST_MONTH -> {
            val first = today.withDayOfMonth(1).minusMonths(1)
            DashboardDateRange(
                from = first,
                toInclusive = first.with(TemporalAdjusters.lastDayOfMonth()),
            )
        }

        DashboardRangePreset.LAST_30_DAYS -> DashboardDateRange(
            from = today.minusDays(29),
            toInclusive = today,
        )

        DashboardRangePreset.THIS_YEAR -> DashboardDateRange(
            from = today.withDayOfYear(1),
            toInclusive = today,
        )

        DashboardRangePreset.ALL_TIME -> DashboardDateRange.ALL_TIME

        DashboardRangePreset.CUSTOM -> normalize(custom.from, custom.toInclusive)
    }

    /** Swaps a reversed custom range so an accidental reversal never hides data. */
    fun normalize(from: LocalDate?, toInclusive: LocalDate?): DashboardDateRange {
        if (from != null && toInclusive != null && from.isAfter(toInclusive)) {
            return DashboardDateRange(from = toInclusive, toInclusive = from)
        }
        return DashboardDateRange(from = from, toInclusive = toInclusive)
    }

    /**
     * Fills an unbounded side from the rows that exist. All-time therefore
     * becomes the exact data span for trend buckets and the summary label,
     * while the SQL query still uses null bounds.
     */
    fun withBounds(
        range: DashboardDateRange,
        earliestDay: LocalDate?,
        latestDay: LocalDate?,
    ): DashboardDateRange = DashboardDateRange(
        from = range.from ?: earliestDay,
        toInclusive = range.toInclusive ?: latestDay,
    )
}
