package com.expensetracker.domain.dashboard

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.time.temporal.TemporalAdjusters
import java.util.Locale

/**
 * Pure trend bucketing. The thresholds match the product brief: daily up to 45
 * inclusive days, weekly Monday-start up to 180, monthly beyond. Buckets are
 * clipped to the selected range and every gap is filled with zero so the chart
 * never invents a shorter axis.
 */
object DashboardTrends {

    const val DAILY_MAX_DAYS: Long = 45L
    const val WEEKLY_MAX_DAYS: Long = 180L

    private val DAY_LABEL: DateTimeFormatter =
        DateTimeFormatter.ofPattern("d MMM yyyy", Locale.ENGLISH)

    private val MONTH_LABEL: DateTimeFormatter =
        DateTimeFormatter.ofPattern("MMM yyyy", Locale.ENGLISH)

    fun granularityFor(from: LocalDate, toInclusive: LocalDate): DashboardTrendGranularity {
        val days = ChronoUnit.DAYS.between(from, toInclusive) + 1
        return when {
            days <= DAILY_MAX_DAYS -> DashboardTrendGranularity.DAILY
            days <= WEEKLY_MAX_DAYS -> DashboardTrendGranularity.WEEKLY
            else -> DashboardTrendGranularity.MONTHLY
        }
    }

    /**
     * Builds one chart series from the per-day spend rows. A reversed range is
     * treated as empty rather than throwing; callers normalize custom ranges
     * before this point.
     */
    fun build(
        range: DashboardDateRange,
        dailySpend: Map<LocalDate, Long>,
    ): DashboardTrend {
        val from = range.from ?: return DashboardTrend.EMPTY
        val to = range.toInclusive ?: return DashboardTrend.EMPTY
        if (to.isBefore(from)) return DashboardTrend.EMPTY

        val granularity = granularityFor(from, to)
        val buckets = when (granularity) {
            DashboardTrendGranularity.DAILY -> dailyBuckets(from, to, dailySpend)
            DashboardTrendGranularity.WEEKLY -> weeklyBuckets(from, to, dailySpend)
            DashboardTrendGranularity.MONTHLY -> monthlyBuckets(from, to, dailySpend)
        }
        return DashboardTrend(
            granularity = granularity,
            buckets = buckets,
            maxSpendMinor = buckets.maxOfOrNull { it.spendMinor } ?: 0L,
        )
    }

    private fun dailyBuckets(
        from: LocalDate,
        to: LocalDate,
        dailySpend: Map<LocalDate, Long>,
    ): List<DashboardTrendBucket> = buildList {
        var day = from
        while (!day.isAfter(to)) {
            add(
                DashboardTrendBucket(
                    start = day,
                    endInclusive = day,
                    spendMinor = dailySpend[day] ?: 0L,
                    label = day.format(DAY_LABEL),
                ),
            )
            day = day.plusDays(1)
        }
    }

    private fun weeklyBuckets(
        from: LocalDate,
        to: LocalDate,
        dailySpend: Map<LocalDate, Long>,
    ): List<DashboardTrendBucket> = buildList {
        var weekStart = from.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
        while (!weekStart.isAfter(to)) {
            val start = if (weekStart.isBefore(from)) from else weekStart
            val weekEnd = weekStart.plusDays(6)
            val end = if (weekEnd.isAfter(to)) to else weekEnd
            add(
                DashboardTrendBucket(
                    start = start,
                    endInclusive = end,
                    spendMinor = spendBetween(start, end, dailySpend),
                    label = start.format(DAY_LABEL),
                ),
            )
            weekStart = weekStart.plusWeeks(1)
        }
    }

    private fun monthlyBuckets(
        from: LocalDate,
        to: LocalDate,
        dailySpend: Map<LocalDate, Long>,
    ): List<DashboardTrendBucket> = buildList {
        var monthStart = from.withDayOfMonth(1)
        while (!monthStart.isAfter(to)) {
            val start = if (monthStart.isBefore(from)) from else monthStart
            val monthEnd = monthStart.with(TemporalAdjusters.lastDayOfMonth())
            val end = if (monthEnd.isAfter(to)) to else monthEnd
            add(
                DashboardTrendBucket(
                    start = start,
                    endInclusive = end,
                    spendMinor = spendBetween(start, end, dailySpend),
                    label = monthStart.format(MONTH_LABEL),
                ),
            )
            monthStart = monthStart.plusMonths(1)
        }
    }

    private fun spendBetween(
        start: LocalDate,
        endInclusive: LocalDate,
        dailySpend: Map<LocalDate, Long>,
    ): Long {
        var total = 0L
        var day = start
        while (!day.isAfter(endInclusive)) {
            total += dailySpend[day] ?: 0L
            day = day.plusDays(1)
        }
        return total
    }
}
