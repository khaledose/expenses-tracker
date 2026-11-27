package com.expensetracker.domain.billing

import java.time.LocalDate
import java.time.ZonedDateTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Pure monthly cycle math. No clock, database, or Android runtime is involved;
 * the same values are used by the filter, reminders, and the Profiles row.
 */
class BillingCycleCalculatorTest {

    private val zone = BillingCycleCalculator.BANK_ZONE

    private val anchor = BillingAnchor(startDay = 21, cycleDays = 31)

    @Test
    fun currentCycleStartsOnTheAnchorDayAndEndsAtTheCycleEnd() {
        val cycle = requireNotNull(
            BillingCycleCalculator.cycleFor(anchor, LocalDate.of(2026, 11, 26)),
        )

        assertEquals(LocalDate.of(2026, 11, 21), cycle.periodStart)
        assertEquals(LocalDate.of(2026, 12, 21), cycle.periodEndInclusive)
        assertEquals(LocalDate.of(2026, 12, 21), cycle.closingDate)
        assertEquals(LocalDate.of(2026, 12, 21), cycle.dueDate)
        assertEquals("2026-11-21..2026-12-21", cycle.periodKey)
    }

    @Test
    fun theStartDateItselfBelongsToItsCycle() {
        val onStart = requireNotNull(
            BillingCycleCalculator.cycleFor(anchor, LocalDate.of(2026, 11, 21)),
        )
        val beforeStart = requireNotNull(
            BillingCycleCalculator.cycleFor(anchor, LocalDate.of(2026, 11, 20)),
        )

        assertEquals(LocalDate.of(2026, 11, 21), onStart.periodStart)
        assertEquals(LocalDate.of(2026, 12, 21), onStart.periodEndInclusive)
        assertEquals(LocalDate.of(2026, 10, 21), beforeStart.periodStart)
        assertEquals(LocalDate.of(2026, 11, 20), beforeStart.periodEndInclusive)
    }

    @Test
    fun cycleLengthChangesTheEndAndDueDate() {
        val thirty = requireNotNull(
            BillingCycleCalculator.cycleFor(
                BillingAnchor(startDay = 21, cycleDays = 30),
                LocalDate.of(2026, 11, 26),
            ),
        )
        val thirtyOne = requireNotNull(
            BillingCycleCalculator.cycleFor(
                BillingAnchor(startDay = 21, cycleDays = 31),
                LocalDate.of(2026, 11, 26),
            ),
        )

        assertEquals(LocalDate.of(2026, 11, 21), thirty.periodStart)
        assertEquals(LocalDate.of(2026, 12, 20), thirty.periodEndInclusive)
        assertEquals(LocalDate.of(2026, 12, 20), thirty.dueDate)
        assertEquals(LocalDate.of(2026, 12, 21), thirtyOne.periodEndInclusive)
        assertEquals(LocalDate.of(2026, 12, 21), thirtyOne.dueDate)
    }

    @Test
    fun aGapAfterAShortCycleMovesToTheNextStartBasedCycle() {
        val short = BillingAnchor(startDay = 21, cycleDays = 10)

        val inGap = requireNotNull(
            BillingCycleCalculator.cycleFor(short, LocalDate.of(2026, 11, 10)),
        )
        val previous = requireNotNull(
            BillingCycleCalculator.lastClosedCycle(short, LocalDate.of(2026, 11, 10)),
        )

        assertEquals(LocalDate.of(2026, 11, 21), inGap.periodStart)
        assertEquals(LocalDate.of(2026, 11, 30), inGap.periodEndInclusive)
        assertEquals(LocalDate.of(2026, 10, 21), previous.periodStart)
        assertEquals(LocalDate.of(2026, 10, 30), previous.periodEndInclusive)
    }

    @Test
    fun previousCycleIsThePreviousMonthlyStart() {
        val current = requireNotNull(
            BillingCycleCalculator.cycleFor(anchor, LocalDate.of(2026, 11, 26)),
        )
        val previous = requireNotNull(
            BillingCycleCalculator.previousCycle(anchor, current),
        )

        assertEquals(LocalDate.of(2026, 10, 21), previous.periodStart)
        assertEquals(LocalDate.of(2026, 11, 20), previous.periodEndInclusive)
        assertEquals(LocalDate.of(2026, 11, 20), previous.dueDate)
    }

    @Test
    fun lastClosedCycleIsTheOneBeforeTheCurrentCycle() {
        val closed = requireNotNull(
            BillingCycleCalculator.lastClosedCycle(anchor, LocalDate.of(2026, 11, 26)),
        )

        assertEquals(LocalDate.of(2026, 10, 21), closed.periodStart)
        assertEquals(LocalDate.of(2026, 11, 20), closed.periodEndInclusive)
        assertEquals(LocalDate.of(2026, 11, 20), closed.dueDate)
    }

    @Test
    fun monthEndClampingIsStickyAcrossFebruary() {
        val monthEnd = BillingAnchor(startDay = 31, cycleDays = 1)

        val january = requireNotNull(
            BillingCycleCalculator.cycleFor(monthEnd, LocalDate.of(2027, 1, 15)),
        )
        val february = requireNotNull(
            BillingCycleCalculator.cycleFor(monthEnd, LocalDate.of(2027, 2, 15)),
        )
        val march = requireNotNull(
            BillingCycleCalculator.cycleFor(monthEnd, LocalDate.of(2027, 3, 15)),
        )

        assertEquals(LocalDate.of(2027, 1, 31), january.periodStart)
        assertEquals(LocalDate.of(2027, 2, 28), february.periodStart)
        assertEquals(LocalDate.of(2027, 3, 31), march.periodStart)
    }

    @Test
    fun leapFebruaryClampsTo29ThenReturnsTo31() {
        val monthEnd = BillingAnchor(startDay = 31, cycleDays = 1)

        val february = requireNotNull(
            BillingCycleCalculator.cycleFor(monthEnd, LocalDate.of(2028, 2, 15)),
        )
        val march = requireNotNull(
            BillingCycleCalculator.cycleFor(monthEnd, LocalDate.of(2028, 3, 15)),
        )

        assertEquals(LocalDate.of(2028, 2, 29), february.periodStart)
        assertEquals(LocalDate.of(2028, 2, 29), february.periodEndInclusive)
        assertEquals(LocalDate.of(2028, 3, 31), march.periodStart)
    }

    @Test
    fun cycleCrossesTheYearBoundary() {
        val december = requireNotNull(
            BillingCycleCalculator.cycleFor(anchor, LocalDate.of(2026, 12, 26)),
        )
        val january = requireNotNull(
            BillingCycleCalculator.cycleFor(anchor, LocalDate.of(2027, 1, 26)),
        )

        assertEquals(LocalDate.of(2026, 12, 21), december.periodStart)
        assertEquals(LocalDate.of(2027, 1, 20), december.periodEndInclusive)
        assertEquals(LocalDate.of(2027, 1, 20), december.dueDate)
        assertEquals(LocalDate.of(2027, 1, 21), january.periodStart)
        assertEquals(LocalDate.of(2027, 2, 20), january.periodEndInclusive)
    }

    @Test
    fun instantsFormAHalfOpenBankLocalWindow() {
        val cycle = requireNotNull(
            BillingCycleCalculator.cycleFor(anchor, LocalDate.of(2026, 11, 26)),
        )

        val lastMoment = ZonedDateTime.of(2026, 12, 21, 23, 59, 59, 0, zone).toInstant()
        val nextMidnight = ZonedDateTime.of(2026, 12, 22, 0, 0, 0, 0, zone).toInstant()

        assertTrue(lastMoment.isAfter(cycle.periodStartInstant))
        assertTrue(lastMoment.isBefore(cycle.periodEndExclusiveInstant))
        assertEquals(nextMidnight, cycle.periodEndExclusiveInstant)
        assertEquals(
            ZonedDateTime.of(2026, 12, 21, 0, 0, 0, 0, zone).toInstant(),
            cycle.dueInstant,
        )
    }

    @Test
    fun invalidAnchorsProduceNoCycle() {
        assertNull(BillingCycleCalculator.cycleFor(null, LocalDate.of(2026, 11, 10)))
        assertNull(
            BillingCycleCalculator.cycleFor(
                BillingAnchor(startDay = 0, cycleDays = 31),
                LocalDate.of(2026, 11, 10),
            ),
        )
        assertNull(
            BillingCycleCalculator.cycleFor(
                BillingAnchor(startDay = 32, cycleDays = 31),
                LocalDate.of(2026, 11, 10),
            ),
        )
        assertNull(
            BillingCycleCalculator.cycleFor(
                BillingAnchor(startDay = 21, cycleDays = 0),
                LocalDate.of(2026, 11, 10),
            ),
        )
        assertNull(
            BillingCycleCalculator.cycleFor(
                BillingAnchor(startDay = 21, cycleDays = 61),
                LocalDate.of(2026, 11, 10),
            ),
        )
        assertFalse(BillingCycleCalculator.isValidAnchor(null))
        assertFalse(BillingCycleCalculator.isValidAnchor(BillingAnchor(32, 31)))
        assertTrue(BillingCycleCalculator.isValidAnchor(BillingAnchor(1, 1)))
        assertTrue(BillingCycleCalculator.isValidAnchor(BillingAnchor(31, 60)))
    }

    @Test
    fun startHelpersClampToTheMonthLength() {
        val monthEnd = BillingAnchor(startDay = 31, cycleDays = 1)

        assertEquals(
            LocalDate.of(2026, 2, 28),
            BillingCycleCalculator.firstStartOnOrAfter(
                monthEnd,
                LocalDate.of(2026, 2, 1),
            ),
        )
        assertEquals(
            LocalDate.of(2026, 3, 31),
            BillingCycleCalculator.firstStartOnOrAfter(
                monthEnd,
                LocalDate.of(2026, 3, 1),
            ),
        )
        assertEquals(
            LocalDate.of(2026, 2, 28),
            BillingCycleCalculator.lastStartOnOrBefore(
                monthEnd,
                LocalDate.of(2026, 3, 15),
            ),
        )
    }

    @Test
    fun legacyClosingDatePreservesTheOldStatementPeriod() {
        val november = BillingCycleCalculator.anchorFromLegacyClosing(
            LocalDate.of(2026, 11, 20),
        )
        assertEquals(21, november.startDay)
        assertEquals(31, november.cycleDays)
        assertTrue(november.isValid)

        val monthEnd = BillingCycleCalculator.anchorFromLegacyClosing(
            LocalDate.of(2027, 1, 31),
        )
        assertEquals(1, monthEnd.startDay)
        assertEquals(31, monthEnd.cycleDays)

        val shortMonth = BillingCycleCalculator.anchorFromLegacyClosing(
            LocalDate.of(2027, 2, 28),
        )
        assertEquals(1, shortMonth.startDay)
        assertEquals(28, shortMonth.cycleDays)

        val lateMonth = BillingCycleCalculator.anchorFromLegacyClosing(
            LocalDate.of(2026, 10, 21),
        )
        assertEquals(22, lateMonth.startDay)
        assertEquals(30, lateMonth.cycleDays)
    }
}
