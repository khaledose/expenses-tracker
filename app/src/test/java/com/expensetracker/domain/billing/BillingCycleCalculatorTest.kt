package com.expensetracker.domain.billing

import java.time.LocalDate
import java.time.ZonedDateTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Pure closing/due math. No clock, database, or Android runtime is involved;
 * the same values are used by the filter and the daily reminder evaluator.
 */
class BillingCycleCalculatorTest {

    private val zone = BillingCycleCalculator.BANK_ZONE

    @Test
    fun octoberPeriodWithClosing20AndDue15IsDueOnDecember15() {
        val cycle = requireNotNull(
            BillingCycleCalculator.cycleFor(
                closingDay = 20,
                dueDay = 15,
                date = LocalDate.of(2026, 11, 10),
            ),
        )

        assertEquals(LocalDate.of(2026, 10, 21), cycle.periodStart)
        assertEquals(LocalDate.of(2026, 11, 20), cycle.periodEndInclusive)
        assertEquals(LocalDate.of(2026, 12, 15), cycle.dueDate)
        assertEquals("2026-10-21..2026-11-20", cycle.periodKey)
    }

    @Test
    fun theClosingDayItselfBelongsToTheClosingPeriod() {
        val onClosing = requireNotNull(
            BillingCycleCalculator.cycleFor(20, 15, LocalDate.of(2026, 11, 20)),
        )
        val afterClosing = requireNotNull(
            BillingCycleCalculator.cycleFor(20, 15, LocalDate.of(2026, 11, 21)),
        )

        assertEquals(LocalDate.of(2026, 11, 20), onClosing.periodEndInclusive)
        assertEquals(LocalDate.of(2026, 12, 15), onClosing.dueDate)
        assertEquals(LocalDate.of(2026, 11, 21), afterClosing.periodStart)
        assertEquals(LocalDate.of(2026, 12, 20), afterClosing.periodEndInclusive)
        assertEquals(LocalDate.of(2027, 1, 15), afterClosing.dueDate)
    }

    @Test
    fun dueDayAfterClosingStaysInTheSameMonth() {
        val cycle = requireNotNull(
            BillingCycleCalculator.cycleFor(20, 25, LocalDate.of(2026, 11, 10)),
        )

        assertEquals(LocalDate.of(2026, 11, 25), cycle.dueDate)
    }

    @Test
    fun dueDayEqualToClosingRollsToTheNextMonth() {
        val cycle = requireNotNull(
            BillingCycleCalculator.cycleFor(20, 20, LocalDate.of(2026, 11, 10)),
        )

        assertEquals(LocalDate.of(2026, 12, 20), cycle.dueDate)
    }

    @Test
    fun closingDay31ClampsInFebruaryAndRollsTheDueDateForward() {
        val nonLeap = requireNotNull(
            BillingCycleCalculator.cycleFor(31, 31, LocalDate.of(2027, 2, 15)),
        )
        val leap = requireNotNull(
            BillingCycleCalculator.cycleFor(31, 31, LocalDate.of(2028, 2, 15)),
        )

        assertEquals(LocalDate.of(2027, 1, 31), nonLeap.periodStart.minusDays(1))
        assertEquals(LocalDate.of(2027, 2, 28), nonLeap.periodEndInclusive)
        assertEquals(LocalDate.of(2027, 3, 31), nonLeap.dueDate)

        assertEquals(LocalDate.of(2028, 2, 29), leap.periodEndInclusive)
        assertEquals(LocalDate.of(2028, 3, 31), leap.dueDate)
    }

    @Test
    fun dueDay31ClampsToFebruaryMonthEnd() {
        val nonLeap = requireNotNull(
            BillingCycleCalculator.cycleEndingOn(
                closingDay = 20,
                dueDay = 31,
                closingDate = LocalDate.of(2027, 2, 20),
            ),
        )
        val leap = requireNotNull(
            BillingCycleCalculator.cycleEndingOn(
                closingDay = 20,
                dueDay = 31,
                closingDate = LocalDate.of(2028, 2, 20),
            ),
        )

        assertEquals(LocalDate.of(2027, 2, 28), nonLeap.dueDate)
        assertEquals(LocalDate.of(2028, 2, 29), leap.dueDate)
    }

    @Test
    fun dueDateCrossesTheYearBoundary() {
        val cycle = requireNotNull(
            BillingCycleCalculator.cycleEndingOn(
                closingDay = 20,
                dueDay = 15,
                closingDate = LocalDate.of(2026, 12, 20),
            ),
        )

        assertEquals(LocalDate.of(2027, 1, 15), cycle.dueDate)
    }

    @Test
    fun previousCycleEndsOnThePreviousClosingDate() {
        val current = requireNotNull(
            BillingCycleCalculator.cycleFor(20, 15, LocalDate.of(2026, 11, 26)),
        )
        val previous = requireNotNull(BillingCycleCalculator.previousCycle(current))

        assertEquals(LocalDate.of(2026, 11, 21), current.periodStart)
        assertEquals(LocalDate.of(2026, 12, 20), current.periodEndInclusive)
        assertEquals(LocalDate.of(2026, 10, 21), previous.periodStart)
        assertEquals(LocalDate.of(2026, 11, 20), previous.periodEndInclusive)
        assertEquals(LocalDate.of(2026, 12, 15), previous.dueDate)
    }

    @Test
    fun lastClosedCycleUsesTheMostRecentClosingNotTheCurrentOne() {
        // Closing 20 / due 25: the invoice that closed on 20 Nov is due 25 Nov,
        // even though 22 Nov is inside the next statement period.
        val cycle = requireNotNull(
            BillingCycleCalculator.lastClosedCycle(20, 25, LocalDate.of(2026, 11, 22)),
        )

        assertEquals(LocalDate.of(2026, 10, 21), cycle.periodStart)
        assertEquals(LocalDate.of(2026, 11, 20), cycle.periodEndInclusive)
        assertEquals(LocalDate.of(2026, 11, 25), cycle.dueDate)
    }

    @Test
    fun lastClosedCycleHandlesDueBeforeClosing() {
        val cycle = requireNotNull(
            BillingCycleCalculator.lastClosedCycle(20, 1, LocalDate.of(2027, 2, 26)),
        )

        assertEquals(LocalDate.of(2027, 2, 20), cycle.periodEndInclusive)
        assertEquals(LocalDate.of(2027, 3, 1), cycle.dueDate)
    }

    @Test
    fun instantsFormAHalfOpenBankLocalWindow() {
        val cycle = requireNotNull(
            BillingCycleCalculator.cycleFor(20, 15, LocalDate.of(2026, 11, 10)),
        )

        val lastMoment = ZonedDateTime.of(2026, 11, 20, 23, 59, 59, 0, zone).toInstant()
        val nextMidnight = ZonedDateTime.of(2026, 11, 21, 0, 0, 0, 0, zone).toInstant()

        assertTrue(lastMoment.isAfter(cycle.periodStartInstant))
        assertTrue(lastMoment.isBefore(cycle.periodEndExclusiveInstant))
        assertEquals(nextMidnight, cycle.periodEndExclusiveInstant)
        assertEquals(
            ZonedDateTime.of(2026, 12, 15, 0, 0, 0, 0, zone).toInstant(),
            cycle.dueInstant,
        )
    }

    @Test
    fun invalidBillingDaysProduceNoCycle() {
        assertNull(BillingCycleCalculator.cycleFor(0, 15, LocalDate.of(2026, 11, 10)))
        assertNull(BillingCycleCalculator.cycleFor(20, 32, LocalDate.of(2026, 11, 10)))
        assertTrue(BillingCycleCalculator.isValidDay(1))
        assertTrue(BillingCycleCalculator.isValidDay(31))
        assertTrue(!BillingCycleCalculator.isValidDay(null))
    }

    @Test
    fun firstAndLastClosingHelpersClampCorrectly() {
        assertEquals(
            LocalDate.of(2026, 2, 28),
            BillingCycleCalculator.firstClosingOnOrAfter(
                LocalDate.of(2026, 2, 1),
                closingDay = 31,
            ),
        )
        assertEquals(
            LocalDate.of(2026, 3, 31),
            BillingCycleCalculator.firstClosingOnOrAfter(
                LocalDate.of(2026, 3, 1),
                closingDay = 31,
            ),
        )
        assertEquals(
            LocalDate.of(2026, 1, 31),
            BillingCycleCalculator.lastClosingOnOrBefore(
                LocalDate.of(2026, 2, 27),
                closingDay = 31,
            ),
        )
    }
}
