package com.expensetracker.domain.dashboard

import java.time.Instant
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DashboardRangesTest {

    @Test
    fun thisMonthStartsOnTheFirstAndEndsToday() {
        val range = DashboardRanges.resolve(
            DashboardRangePreset.THIS_MONTH,
            LocalDate.of(2026, 11, 25),
        )

        assertEquals(LocalDate.of(2026, 11, 1), range.from)
        assertEquals(LocalDate.of(2026, 11, 25), range.toInclusive)
        assertEquals(25L, range.dayCount)
    }

    @Test
    fun thisMonthAtAJanuaryBoundaryStaysInTheNewYear() {
        val range = DashboardRanges.resolve(
            DashboardRangePreset.THIS_MONTH,
            LocalDate.of(2027, 1, 3),
        )

        assertEquals(LocalDate.of(2027, 1, 1), range.from)
        assertEquals(LocalDate.of(2027, 1, 3), range.toInclusive)
    }

    @Test
    fun lastMonthInJanuaryCrossesTheYear() {
        val range = DashboardRanges.resolve(
            DashboardRangePreset.LAST_MONTH,
            LocalDate.of(2027, 1, 15),
        )

        assertEquals(LocalDate.of(2026, 12, 1), range.from)
        assertEquals(LocalDate.of(2026, 12, 31), range.toInclusive)
    }

    @Test
    fun lastMonthInLeapYearUsesFebruary29() {
        val range = DashboardRanges.resolve(
            DashboardRangePreset.LAST_MONTH,
            LocalDate.of(2024, 3, 31),
        )

        assertEquals(LocalDate.of(2024, 2, 1), range.from)
        assertEquals(LocalDate.of(2024, 2, 29), range.toInclusive)
        assertEquals(29L, range.dayCount)
    }

    @Test
    fun lastMonthInANonLeapYearUsesFebruary28() {
        val range = DashboardRanges.resolve(
            DashboardRangePreset.LAST_MONTH,
            LocalDate.of(2025, 3, 1),
        )

        assertEquals(LocalDate.of(2025, 2, 1), range.from)
        assertEquals(LocalDate.of(2025, 2, 28), range.toInclusive)
    }

    @Test
    fun lastThirtyDaysSpanIsInclusiveAndCrossesTheYear() {
        val range = DashboardRanges.resolve(
            DashboardRangePreset.LAST_30_DAYS,
            LocalDate.of(2026, 1, 10),
        )

        assertEquals(LocalDate.of(2025, 12, 12), range.from)
        assertEquals(LocalDate.of(2026, 1, 10), range.toInclusive)
        assertEquals(30L, range.dayCount)
    }

    @Test
    fun thisYearStartsOnJanuaryFirst() {
        val range = DashboardRanges.resolve(
            DashboardRangePreset.THIS_YEAR,
            LocalDate.of(2026, 11, 26),
        )

        assertEquals(LocalDate.of(2026, 1, 1), range.from)
        assertEquals(LocalDate.of(2026, 11, 26), range.toInclusive)
    }

    @Test
    fun allTimeIsUnbounded() {
        val range = DashboardRanges.resolve(
            DashboardRangePreset.ALL_TIME,
            LocalDate.of(2026, 11, 26),
        )

        assertTrue(range.isAllTime)
        assertNull(range.from)
        assertNull(range.toInclusive)
        assertNull(range.startInstant)
        assertNull(range.endExclusiveInstant)
        assertNull(range.dayCount)
    }

    @Test
    fun customRangeReversalIsSwapped() {
        val range = DashboardRanges.resolve(
            preset = DashboardRangePreset.CUSTOM,
            today = LocalDate.of(2026, 11, 26),
            custom = DashboardDateRange(
                from = LocalDate.of(2026, 11, 20),
                toInclusive = LocalDate.of(2026, 11, 10),
            ),
        )

        assertEquals(LocalDate.of(2026, 11, 10), range.from)
        assertEquals(LocalDate.of(2026, 11, 20), range.toInclusive)
    }

    @Test
    fun customRangeKeepsOneSidedBounds() {
        val fromOnly = DashboardRanges.resolve(
            preset = DashboardRangePreset.CUSTOM,
            today = LocalDate.of(2026, 11, 26),
            custom = DashboardDateRange(from = LocalDate.of(2026, 11, 10), toInclusive = null),
        )
        val toOnly = DashboardRanges.resolve(
            preset = DashboardRangePreset.CUSTOM,
            today = LocalDate.of(2026, 11, 26),
            custom = DashboardDateRange(from = null, toInclusive = LocalDate.of(2026, 11, 10)),
        )

        assertEquals(LocalDate.of(2026, 11, 10), fromOnly.from)
        assertNull(fromOnly.toInclusive)
        assertNull(toOnly.from)
        assertEquals(LocalDate.of(2026, 11, 10), toOnly.toInclusive)
    }

    @Test
    fun allTimeIsFilledFromTheDataBoundsForLabels() {
        val effective = DashboardRanges.withBounds(
            range = DashboardDateRange.ALL_TIME,
            earliestDay = LocalDate.of(2024, 2, 29),
            latestDay = LocalDate.of(2026, 11, 25),
        )

        assertEquals(LocalDate.of(2024, 2, 29), effective.from)
        assertEquals(LocalDate.of(2026, 11, 25), effective.toInclusive)
    }

    @Test
    fun oneSidedRangeOnlyFillsTheMissingSide() {
        val effective = DashboardRanges.withBounds(
            range = DashboardDateRange(from = LocalDate.of(2026, 1, 1), toInclusive = null),
            earliestDay = LocalDate.of(2024, 2, 29),
            latestDay = LocalDate.of(2026, 11, 25),
        )

        assertEquals(LocalDate.of(2026, 1, 1), effective.from)
        assertEquals(LocalDate.of(2026, 11, 25), effective.toInclusive)
    }

    @Test
    fun emptyBoundsLeaveAllTimeUnbounded() {
        val effective = DashboardRanges.withBounds(
            range = DashboardDateRange.ALL_TIME,
            earliestDay = null,
            latestDay = null,
        )

        assertTrue(effective.isAllTime)
    }

    @Test
    fun cairoWindowIsHalfOpenAcrossMidnight() {
        val range = DashboardDateRange(
            from = LocalDate.of(2026, 11, 25),
            toInclusive = LocalDate.of(2026, 11, 25),
        )

        // Egypt is UTC+2 on these dates, so local midnight is 22:00Z the day before.
        assertEquals(Instant.parse("2026-11-24T22:00:00Z"), range.startInstant)
        assertEquals(Instant.parse("2026-11-25T22:00:00Z"), range.endExclusiveInstant)
    }
}
