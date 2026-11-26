package com.expensetracker.domain.dashboard

import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DashboardTrendsTest {

    @Test
    fun granularityThresholdsAreInclusive() {
        val start = LocalDate.of(2026, 1, 1)

        assertEquals(
            DashboardTrendGranularity.DAILY,
            DashboardTrends.granularityFor(start, start.plusDays(44)),
        )
        assertEquals(
            DashboardTrendGranularity.WEEKLY,
            DashboardTrends.granularityFor(start, start.plusDays(45)),
        )
        assertEquals(
            DashboardTrendGranularity.WEEKLY,
            DashboardTrends.granularityFor(start, start.plusDays(179)),
        )
        assertEquals(
            DashboardTrendGranularity.MONTHLY,
            DashboardTrends.granularityFor(start, start.plusDays(180)),
        )
    }

    @Test
    fun dailyBucketsFillEveryGap() {
        val trend = DashboardTrends.build(
            range = DashboardDateRange(
                from = LocalDate.of(2026, 11, 24),
                toInclusive = LocalDate.of(2026, 11, 27),
            ),
            dailySpend = mapOf(
                LocalDate.of(2026, 11, 24) to 1_000L,
                LocalDate.of(2026, 11, 26) to 3_000L,
            ),
        )

        assertEquals(DashboardTrendGranularity.DAILY, trend.granularity)
        assertEquals(4, trend.buckets.size)
        assertEquals(listOf(1_000L, 0L, 3_000L, 0L), trend.buckets.map { it.spendMinor })
        assertEquals(3_000L, trend.maxSpendMinor)
        assertEquals("24 Nov 2026", trend.buckets.first().label)
        assertEquals("27 Nov 2026", trend.buckets.last().label)
    }

    @Test
    fun dailyBucketLabelsAreCalendarDatesAcrossTheYearBoundary() {
        val trend = DashboardTrends.build(
            range = DashboardDateRange(
                from = LocalDate.of(2026, 12, 31),
                toInclusive = LocalDate.of(2027, 1, 1),
            ),
            dailySpend = emptyMap(),
        )

        assertEquals(DashboardTrendGranularity.DAILY, trend.granularity)
        assertEquals(2, trend.buckets.size)
        assertEquals("31 Dec 2026", trend.buckets[0].label)
        assertEquals("1 Jan 2027", trend.buckets[1].label)
        assertEquals(LocalDate.of(2026, 12, 31), trend.buckets[0].start)
        assertEquals(LocalDate.of(2027, 1, 1), trend.buckets[1].endInclusive)
    }

    @Test
    fun weeklyBucketsStartOnMondayAndClipTheRange() {
        // 2026-10-24 is a Saturday; 2026-12-08 is a Tuesday (46 days).
        val trend = DashboardTrends.build(
            range = DashboardDateRange(
                from = LocalDate.of(2026, 10, 24),
                toInclusive = LocalDate.of(2026, 12, 8),
            ),
            dailySpend = mapOf(
                LocalDate.of(2026, 10, 24) to 100L,
                LocalDate.of(2026, 10, 25) to 200L,
                LocalDate.of(2026, 11, 30) to 300L,
                LocalDate.of(2026, 12, 7) to 400L,
                LocalDate.of(2026, 12, 8) to 500L,
            ),
        )

        assertEquals(DashboardTrendGranularity.WEEKLY, trend.granularity)
        assertEquals(8, trend.buckets.size)
        assertEquals(LocalDate.of(2026, 10, 24), trend.buckets[0].start)
        assertEquals(LocalDate.of(2026, 10, 25), trend.buckets[0].endInclusive)
        assertEquals(300L, trend.buckets[0].spendMinor)
        assertEquals(LocalDate.of(2026, 10, 26), trend.buckets[1].start)
        assertEquals(LocalDate.of(2026, 11, 1), trend.buckets[1].endInclusive)
        assertEquals(0L, trend.buckets[1].spendMinor)
        assertEquals(LocalDate.of(2026, 11, 30), trend.buckets[6].start)
        assertEquals(LocalDate.of(2026, 12, 6), trend.buckets[6].endInclusive)
        assertEquals(300L, trend.buckets[6].spendMinor)
        assertEquals(LocalDate.of(2026, 12, 7), trend.buckets[7].start)
        assertEquals(LocalDate.of(2026, 12, 8), trend.buckets[7].endInclusive)
        assertEquals(900L, trend.buckets[7].spendMinor)
        assertEquals("24 Oct 2026", trend.buckets[0].label)
    }

    @Test
    fun weeklyBucketsCrossTheYearBoundary() {
        // 2025-11-01 is a Saturday; 2026-01-06 is a Tuesday (67 days).
        val trend = DashboardTrends.build(
            range = DashboardDateRange(
                from = LocalDate.of(2025, 11, 1),
                toInclusive = LocalDate.of(2026, 1, 6),
            ),
            dailySpend = mapOf(
                LocalDate.of(2025, 12, 31) to 10L,
                LocalDate.of(2026, 1, 1) to 20L,
                LocalDate.of(2026, 1, 5) to 30L,
                LocalDate.of(2026, 1, 6) to 40L,
            ),
        )

        assertEquals(11, trend.buckets.size)
        val yearBoundary = trend.buckets.first {
            it.start == LocalDate.of(2025, 12, 29)
        }
        assertEquals(LocalDate.of(2026, 1, 4), yearBoundary.endInclusive)
        assertEquals(30L, yearBoundary.spendMinor)
        val last = trend.buckets.last()
        assertEquals(LocalDate.of(2026, 1, 5), last.start)
        assertEquals(LocalDate.of(2026, 1, 6), last.endInclusive)
        assertEquals(70L, last.spendMinor)
    }

    @Test
    fun monthlyBucketsUseCalendarMonthsAndLeapFebruary() {
        // 209 days, so the chart switches to monthly buckets.
        val trend = DashboardTrends.build(
            range = DashboardDateRange(
                from = LocalDate.of(2024, 1, 15),
                toInclusive = LocalDate.of(2024, 8, 10),
            ),
            dailySpend = mapOf(
                LocalDate.of(2024, 1, 15) to 100L,
                LocalDate.of(2024, 2, 29) to 200L,
                LocalDate.of(2024, 8, 10) to 300L,
            ),
        )

        assertEquals(DashboardTrendGranularity.MONTHLY, trend.granularity)
        assertEquals(8, trend.buckets.size)
        assertEquals(LocalDate.of(2024, 1, 15), trend.buckets[0].start)
        assertEquals(LocalDate.of(2024, 1, 31), trend.buckets[0].endInclusive)
        assertEquals(100L, trend.buckets[0].spendMinor)
        assertEquals(LocalDate.of(2024, 2, 1), trend.buckets[1].start)
        assertEquals(LocalDate.of(2024, 2, 29), trend.buckets[1].endInclusive)
        assertEquals(200L, trend.buckets[1].spendMinor)
        assertEquals(LocalDate.of(2024, 8, 1), trend.buckets[7].start)
        assertEquals(LocalDate.of(2024, 8, 10), trend.buckets[7].endInclusive)
        assertEquals(300L, trend.buckets[7].spendMinor)
        assertEquals("Jan 2024", trend.buckets[0].label)
        assertEquals("Feb 2024", trend.buckets[1].label)
    }

    @Test
    fun monthlyBucketsSpanMoreThanOneYear() {
        val trend = DashboardTrends.build(
            range = DashboardDateRange(
                from = LocalDate.of(2025, 11, 20),
                toInclusive = LocalDate.of(2026, 6, 3),
            ),
            dailySpend = emptyMap(),
        )

        assertEquals(8, trend.buckets.size)
        assertEquals(
            listOf(
                "Nov 2025",
                "Dec 2025",
                "Jan 2026",
                "Feb 2026",
                "Mar 2026",
                "Apr 2026",
                "May 2026",
                "Jun 2026",
            ),
            trend.buckets.map { it.label },
        )
        assertTrue(trend.buckets.all { it.spendMinor == 0L })
    }

    @Test
    fun unboundedOrReversedRangesProduceAnEmptyTrend() {
        assertTrue(DashboardTrends.build(DashboardDateRange.ALL_TIME, emptyMap()).isEmpty)
        assertTrue(
            DashboardTrends.build(
                range = DashboardDateRange(
                    from = LocalDate.of(2026, 11, 25),
                    toInclusive = LocalDate.of(2026, 11, 24),
                ),
                dailySpend = emptyMap(),
            ).isEmpty,
        )
    }
}
