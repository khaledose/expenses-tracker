package com.expensetracker.domain.budget

import com.expensetracker.domain.model.Budget
import com.expensetracker.domain.model.BudgetPeriodType
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.UUID
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BudgetPeriodsTest {

    private fun budget(
        type: BudgetPeriodType,
        start: LocalDate = LocalDate.of(2026, 11, 1),
        end: LocalDate? = null,
        intervalDays: Int? = null,
        amountMinor: Long = 100_000L,
        thresholdPercent: Int = 80,
    ): Budget = Budget(
        id = UUID.randomUUID().toString(),
        categoryId = "category",
        amountMinor = amountMinor,
        currency = "EGP",
        periodType = type,
        intervalDays = intervalDays,
        startDate = start,
        endDate = end,
        thresholdPercent = thresholdPercent,
        createdAt = Instant.parse("2026-11-01T00:00:00Z"),
        updatedAt = Instant.parse("2026-11-01T00:00:00Z"),
    )

    @Test
    fun weeklyRunsMondayThroughSundayAcrossAMonthBoundary() {
        val weekly = budget(BudgetPeriodType.WEEKLY)

        val sunday = BudgetPeriods.periodFor(weekly, LocalDate.of(2026, 11, 29))!!
        assertEquals(LocalDate.of(2026, 11, 23), sunday.startDate)
        assertEquals(LocalDate.of(2026, 11, 29), sunday.endDateInclusive)
        assertEquals("WEEKLY:2026-11-23", sunday.key)

        // Tuesday 1 December belongs to the week starting Monday 30 November.
        val tuesday = BudgetPeriods.periodFor(weekly, LocalDate.of(2026, 12, 1))!!
        assertEquals(LocalDate.of(2026, 11, 30), tuesday.startDate)
        assertEquals(LocalDate.of(2026, 12, 6), tuesday.endDateInclusive)

        val monday = BudgetPeriods.periodFor(weekly, LocalDate.of(2026, 11, 30))!!
        assertEquals(tuesday.startDate, monday.startDate)
        assertEquals(tuesday.key, monday.key)
    }

    @Test
    fun weeklyRunsAcrossTheYearBoundary() {
        val weekly = budget(BudgetPeriodType.WEEKLY)

        val friday = BudgetPeriods.periodFor(weekly, LocalDate.of(2027, 1, 1))!!
        assertEquals(LocalDate.of(2026, 12, 28), friday.startDate)
        assertEquals(LocalDate.of(2027, 1, 3), friday.endDateInclusive)
    }

    @Test
    fun monthlyCoversTheWholeCalendarMonthIncludingShortAndLeapFebruary() {
        val monthly = budget(BudgetPeriodType.MONTHLY)

        val december = BudgetPeriods.periodFor(monthly, LocalDate.of(2026, 12, 15))!!
        assertEquals(LocalDate.of(2026, 12, 1), december.startDate)
        assertEquals(LocalDate.of(2026, 12, 31), december.endDateInclusive)
        assertEquals("MONTHLY:2026-12", december.key)

        val feb2027 = BudgetPeriods.periodFor(monthly, LocalDate.of(2027, 2, 10))!!
        assertEquals(LocalDate.of(2027, 2, 1), feb2027.startDate)
        assertEquals(LocalDate.of(2027, 2, 28), feb2027.endDateInclusive)

        val feb2028 = BudgetPeriods.periodFor(monthly, LocalDate.of(2028, 2, 10))!!
        assertEquals(LocalDate.of(2028, 2, 1), feb2028.startDate)
        assertEquals(LocalDate.of(2028, 2, 29), feb2028.endDateInclusive)
    }

    @Test
    fun everyNDaysIsAnchoredOnTheStartDateAndNeverRollsOver() {
        val everyTen = budget(
            type = BudgetPeriodType.EVERY_N_DAYS,
            start = LocalDate.of(2026, 11, 10),
            intervalDays = 10,
        )

        val first = BudgetPeriods.periodFor(everyTen, LocalDate.of(2026, 11, 10))!!
        assertEquals(LocalDate.of(2026, 11, 10), first.startDate)
        assertEquals(LocalDate.of(2026, 11, 19), first.endDateInclusive)
        assertEquals(first.key, BudgetPeriods.periodFor(everyTen, LocalDate.of(2026, 11, 19))!!.key)

        val second = BudgetPeriods.periodFor(everyTen, LocalDate.of(2026, 11, 20))!!
        assertEquals(LocalDate.of(2026, 11, 20), second.startDate)
        assertEquals(LocalDate.of(2026, 11, 29), second.endDateInclusive)

        // Crossing into the next month does not reset the anchor.
        val third = BudgetPeriods.periodFor(everyTen, LocalDate.of(2026, 11, 30))!!
        assertEquals(LocalDate.of(2026, 11, 30), third.startDate)
        assertEquals(LocalDate.of(2026, 12, 9), third.endDateInclusive)
        assertEquals(BudgetPeriodType.EVERY_N_DAYS, third.type)
    }

    @Test
    fun everyNDaysBeforeTheAnchorHasNoPeriod() {
        val everyTen = budget(
            type = BudgetPeriodType.EVERY_N_DAYS,
            start = LocalDate.of(2026, 11, 10),
            intervalDays = 10,
        )

        assertNull(BudgetPeriods.periodFor(everyTen, LocalDate.of(2026, 11, 9)))
        assertTrue(BudgetPeriods.isUpcoming(everyTen, LocalDate.of(2026, 11, 9)))
        assertFalse(BudgetPeriods.isUpcoming(everyTen, LocalDate.of(2026, 11, 10)))
    }

    @Test
    fun fixedRangeIsOneOffAndReportsEndedAfterItsLastDay() {
        val fixed = budget(
            type = BudgetPeriodType.FIXED,
            start = LocalDate.of(2026, 11, 1),
            end = LocalDate.of(2026, 11, 20),
        )

        val inside = BudgetPeriods.periodFor(fixed, LocalDate.of(2026, 11, 20))!!
        assertEquals(LocalDate.of(2026, 11, 1), inside.startDate)
        assertEquals(LocalDate.of(2026, 11, 20), inside.endDateInclusive)
        assertFalse(BudgetPeriods.isEnded(fixed, LocalDate.of(2026, 11, 20)))

        // The range is still shown after the end so the final spend is visible.
        val after = BudgetPeriods.periodFor(fixed, LocalDate.of(2026, 11, 26))!!
        assertEquals(inside, after)
        assertTrue(BudgetPeriods.isEnded(fixed, LocalDate.of(2026, 11, 26)))

        val progress = BudgetMath.progress(
            budget = fixed,
            today = LocalDate.of(2026, 11, 26),
            spentMinor = 80_000,
        )
        assertEquals(BudgetStanding.ENDED, progress.standing)
        assertEquals(80_000L, progress.spentMinor)
    }

    @Test
    fun fixedBeforeStartIsUpcoming() {
        val fixed = budget(
            type = BudgetPeriodType.FIXED,
            start = LocalDate.of(2026, 12, 1),
            end = LocalDate.of(2026, 12, 10),
        )

        assertTrue(BudgetPeriods.isUpcoming(fixed, LocalDate.of(2026, 11, 26)))
        assertEquals(
            BudgetStanding.UPCOMING,
            BudgetMath.progress(fixed, LocalDate.of(2026, 11, 26), 0L).standing,
        )
    }

    @Test
    fun cairoDateAndSpendWindowUseBankLocalMidnight() {
        // 22:30 UTC on 29 November is 00:30 on 30 November in Cairo (UTC+2).
        assertEquals(
            LocalDate.of(2026, 11, 30),
            BudgetCalendar.dateOf(Instant.parse("2026-11-29T22:30:00Z")),
        )
        // 21:59 UTC is 23:59 the same Cairo day.
        assertEquals(
            LocalDate.of(2026, 11, 29),
            BudgetCalendar.dateOf(Instant.parse("2026-11-29T21:59:00Z")),
        )

        val monthly = budget(BudgetPeriodType.MONTHLY)
        val november = BudgetPeriods.periodFor(monthly, LocalDate.of(2026, 11, 15))!!
        val zone = ZoneId.of("Africa/Cairo")
        assertEquals(
            LocalDate.of(2026, 11, 1).atStartOfDay(zone).toInstant(),
            november.startInstant,
        )
        // Exclusive end is midnight on 1 December, i.e. 22:00 UTC on 30 November.
        assertEquals(Instant.parse("2026-11-30T22:00:00Z"), november.endExclusiveInstant)
        assertEquals(
            Instant.parse("2026-10-31T22:00:00Z"),
            BudgetCalendar.startOfDay(LocalDate.of(2026, 11, 1)),
        )
    }

    @Test
    fun weeklyCairoBoundaryPutsLateSundayUtcTimeInMonday() {
        val weekly = budget(BudgetPeriodType.WEEKLY)
        // Sunday 29 November 23:30 UTC is Monday 30 November 01:30 in Cairo.
        val period = BudgetPeriods.periodFor(
            weekly,
            BudgetCalendar.dateOf(Instant.parse("2026-11-29T23:30:00Z")),
        )!!
        assertEquals(LocalDate.of(2026, 11, 30), period.startDate)
    }

    @Test
    fun periodKeysAreStableAndPeriodsDoNotOverlap() {
        val monthly = budget(BudgetPeriodType.MONTHLY)
        val november = BudgetPeriods.periodFor(monthly, LocalDate.of(2026, 11, 1))!!
        val december = BudgetPeriods.periodFor(monthly, LocalDate.of(2026, 12, 1))!!

        assertTrue(november.key != december.key)
        assertEquals(november.endDateInclusive.plusDays(1), december.startDate)
        assertTrue(november.endExclusiveInstant <= december.startInstant)
    }

    @Test
    fun thresholdRoundsUpToTheNextMinorUnit() {
        assertEquals(800_000L, BudgetMath.thresholdMinor(1_000_000L, 80))
        assertEquals(110L, BudgetMath.thresholdMinor(333L, 33))
        assertEquals(1L, BudgetMath.thresholdMinor(1L, 1))
        assertEquals(0L, BudgetMath.thresholdMinor(0L, 80))
    }

    @Test
    fun exceedWinsOverNearAtExactlyTheLimit() {
        val monthly = budget(BudgetPeriodType.MONTHLY, amountMinor = 100_000L, thresholdPercent = 80)

        val below = BudgetMath.progress(monthly, LocalDate.of(2026, 11, 26), 70_000L)
        assertEquals(BudgetStanding.ON_TRACK, below.standing)
        assertEquals(30_000L, below.remainingMinor)

        val near = BudgetMath.progress(monthly, LocalDate.of(2026, 11, 26), 80_000L)
        assertEquals(BudgetStanding.NEAR_LIMIT, near.standing)

        val atLimit = BudgetMath.progress(monthly, LocalDate.of(2026, 11, 26), 100_000L)
        assertEquals(BudgetStanding.EXCEEDED, atLimit.standing)
        assertEquals(0L, atLimit.overByMinor)

        val over = BudgetMath.progress(monthly, LocalDate.of(2026, 11, 26), 125_000L)
        assertEquals(BudgetStanding.EXCEEDED, over.standing)
        assertEquals(25_000L, over.overByMinor)
        assertEquals(1f, over.usedFraction)
    }

    @Test
    fun creditsAreReportedSeparatelyAndNeverReduceSpend() {
        val monthly = budget(BudgetPeriodType.MONTHLY, amountMinor = 100_000L)
        val progress = BudgetMath.progress(
            budget = monthly,
            today = LocalDate.of(2026, 11, 26),
            spentMinor = 90_000L,
            creditsMinor = 60_000L,
        )

        assertEquals(90_000L, progress.spentMinor)
        assertEquals(60_000L, progress.creditsMinor)
        assertEquals(BudgetStanding.NEAR_LIMIT, progress.standing)
        assertEquals(10_000L, progress.remainingMinor)
    }

    @Test
    fun noRolloverBecauseEachPeriodIsDerivedIndependently() {
        val monthly = budget(BudgetPeriodType.MONTHLY, amountMinor = 100_000L)
        val november = BudgetPeriods.periodFor(monthly, LocalDate.of(2026, 11, 30))!!
        val december = BudgetPeriods.periodFor(monthly, LocalDate.of(2026, 12, 1))!!

        // November "unused" 40,000 is not added to December; December starts at
        // the stored limit and a fresh, non-overlapping spend window.
        assertTrue(november.endExclusiveInstant <= december.startInstant)
        val decemberProgress = BudgetMath.progress(monthly, LocalDate.of(2026, 12, 1), 0L)
        assertEquals(100_000L, decemberProgress.limitMinor)
        assertEquals(100_000L, decemberProgress.remainingMinor)
        assertEquals(0f, decemberProgress.usedFraction)
    }
}
