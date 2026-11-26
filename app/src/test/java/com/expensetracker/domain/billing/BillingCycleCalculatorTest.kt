package com.expensetracker.domain.billing

import java.time.LocalDate
import java.time.ZonedDateTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Pure monthly anchor math. No clock, database, or Android runtime is
 * involved; the same values are used by the filter, reminders, and the
 * Profiles row.
 */
class BillingCycleCalculatorTest {

    private val zone = BillingCycleCalculator.BANK_ZONE

    private val dueNextMonth = BillingAnchor(
        closingDate = LocalDate.of(2026, 11, 20),
        dueDate = LocalDate.of(2026, 12, 15),
    )

    @Test
    fun octoberPeriodWithClosing20AndDue15IsDueOnDecember15() {
        val cycle = requireNotNull(
            BillingCycleCalculator.cycleFor(dueNextMonth, LocalDate.of(2026, 11, 10)),
        )

        assertEquals(LocalDate.of(2026, 10, 21), cycle.periodStart)
        assertEquals(LocalDate.of(2026, 11, 20), cycle.closingDate)
        assertEquals(LocalDate.of(2026, 11, 20), cycle.periodEndInclusive)
        assertEquals(LocalDate.of(2026, 12, 15), cycle.dueDate)
        assertEquals("2026-10-21..2026-11-20", cycle.periodKey)
    }

    @Test
    fun theClosingDateItselfBelongsToTheClosingPeriod() {
        val onClosing = requireNotNull(
            BillingCycleCalculator.cycleFor(dueNextMonth, LocalDate.of(2026, 11, 20)),
        )
        val afterClosing = requireNotNull(
            BillingCycleCalculator.cycleFor(dueNextMonth, LocalDate.of(2026, 11, 21)),
        )

        assertEquals(LocalDate.of(2026, 11, 20), onClosing.periodEndInclusive)
        assertEquals(LocalDate.of(2026, 12, 15), onClosing.dueDate)
        assertEquals(LocalDate.of(2026, 11, 21), afterClosing.periodStart)
        assertEquals(LocalDate.of(2026, 12, 20), afterClosing.periodEndInclusive)
        assertEquals(LocalDate.of(2027, 1, 15), afterClosing.dueDate)
    }

    @Test
    fun dueDateInTheSameMonthStaysInTheSameMonth() {
        val anchor = BillingAnchor(
            closingDate = LocalDate.of(2026, 11, 20),
            dueDate = LocalDate.of(2026, 11, 25),
        )
        val cycle = requireNotNull(
            BillingCycleCalculator.cycleFor(anchor, LocalDate.of(2026, 11, 10)),
        )

        assertEquals(LocalDate.of(2026, 11, 25), cycle.dueDate)

        val december = requireNotNull(
            BillingCycleCalculator.cycleFor(anchor, LocalDate.of(2026, 12, 10)),
        )
        assertEquals(LocalDate.of(2026, 12, 20), december.closingDate)
        assertEquals(LocalDate.of(2026, 12, 25), december.dueDate)
    }

    @Test
    fun dueDateInTheNextMonthKeepsTheMonthOffsetForEveryCycle() {
        val december = requireNotNull(
            BillingCycleCalculator.cycleFor(dueNextMonth, LocalDate.of(2026, 12, 1)),
        )
        val january = requireNotNull(
            BillingCycleCalculator.cycleFor(dueNextMonth, LocalDate.of(2027, 1, 1)),
        )

        assertEquals(LocalDate.of(2026, 12, 20), december.closingDate)
        assertEquals(LocalDate.of(2027, 1, 15), december.dueDate)
        assertEquals(LocalDate.of(2027, 1, 20), january.closingDate)
        assertEquals(LocalDate.of(2027, 2, 15), january.dueDate)
    }

    @Test
    fun monthEndClampingIsStickyAcrossFebruary() {
        val anchor = BillingAnchor(
            closingDate = LocalDate.of(2027, 1, 31),
            dueDate = LocalDate.of(2027, 2, 28),
        )

        val february = requireNotNull(
            BillingCycleCalculator.cycleFor(anchor, LocalDate.of(2027, 2, 15)),
        )
        val march = requireNotNull(
            BillingCycleCalculator.cycleFor(anchor, LocalDate.of(2027, 3, 1)),
        )
        val april = requireNotNull(
            BillingCycleCalculator.cycleFor(anchor, LocalDate.of(2027, 4, 1)),
        )

        assertEquals(LocalDate.of(2027, 2, 28), february.closingDate)
        assertEquals(LocalDate.of(2027, 3, 31), march.closingDate)
        assertEquals(LocalDate.of(2027, 4, 30), april.closingDate)
        // The anchor due was one month after the close, so it stays one month
        // after each closing.
        assertEquals(LocalDate.of(2027, 3, 28), february.dueDate)
        assertEquals(LocalDate.of(2027, 4, 28), march.dueDate)
    }

    @Test
    fun leapFebruaryClampsTo29ThenReturnsTo31() {
        val anchor = BillingAnchor(
            closingDate = LocalDate.of(2028, 1, 31),
            dueDate = LocalDate.of(2028, 2, 29),
        )

        val february = requireNotNull(
            BillingCycleCalculator.cycleFor(anchor, LocalDate.of(2028, 2, 15)),
        )
        val march = requireNotNull(
            BillingCycleCalculator.cycleFor(anchor, LocalDate.of(2028, 3, 1)),
        )

        assertEquals(LocalDate.of(2028, 2, 29), february.closingDate)
        assertEquals(LocalDate.of(2028, 3, 31), march.closingDate)
    }

    @Test
    fun dueDateCrossesTheYearBoundary() {
        val cycle = requireNotNull(
            BillingCycleCalculator.cycleEndingOn(
                anchor = dueNextMonth,
                closingDate = LocalDate.of(2026, 12, 20),
            ),
        )

        assertEquals(LocalDate.of(2027, 1, 15), cycle.dueDate)
    }

    @Test
    fun previousCycleEndsOnThePreviousClosingDate() {
        val current = requireNotNull(
            BillingCycleCalculator.cycleFor(dueNextMonth, LocalDate.of(2026, 11, 26)),
        )
        val previous = requireNotNull(
            BillingCycleCalculator.previousCycle(dueNextMonth, current),
        )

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
        val anchor = BillingAnchor(
            closingDate = LocalDate.of(2026, 11, 20),
            dueDate = LocalDate.of(2026, 11, 25),
        )
        val cycle = requireNotNull(
            BillingCycleCalculator.lastClosedCycle(anchor, LocalDate.of(2026, 11, 22)),
        )

        assertEquals(LocalDate.of(2026, 10, 21), cycle.periodStart)
        assertEquals(LocalDate.of(2026, 11, 20), cycle.periodEndInclusive)
        assertEquals(LocalDate.of(2026, 11, 25), cycle.dueDate)
    }

    @Test
    fun lastClosedCycleHandlesDueBeforeClosing() {
        val anchor = BillingAnchor(
            closingDate = LocalDate.of(2027, 2, 20),
            dueDate = LocalDate.of(2027, 3, 1),
        )
        val cycle = requireNotNull(
            BillingCycleCalculator.lastClosedCycle(anchor, LocalDate.of(2027, 2, 26)),
        )

        assertEquals(LocalDate.of(2027, 2, 20), cycle.periodEndInclusive)
        assertEquals(LocalDate.of(2027, 3, 1), cycle.dueDate)
    }

    @Test
    fun instantsFormAHalfOpenBankLocalWindow() {
        val cycle = requireNotNull(
            BillingCycleCalculator.cycleFor(dueNextMonth, LocalDate.of(2026, 11, 10)),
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
    fun invalidAnchorsProduceNoCycle() {
        assertNull(BillingCycleCalculator.cycleFor(null, LocalDate.of(2026, 11, 10)))
        assertNull(
            BillingCycleCalculator.cycleFor(
                BillingAnchor(
                    closingDate = LocalDate.of(2026, 11, 20),
                    dueDate = LocalDate.of(2026, 11, 20),
                ),
                LocalDate.of(2026, 11, 10),
            ),
        )
        assertNull(
            BillingCycleCalculator.cycleFor(
                BillingAnchor(
                    closingDate = LocalDate.of(2026, 11, 20),
                    dueDate = LocalDate.of(2026, 11, 19),
                ),
                LocalDate.of(2026, 11, 10),
            ),
        )
        assertFalse(BillingCycleCalculator.isValidAnchor(null))
        assertTrue(BillingCycleCalculator.isValidAnchor(dueNextMonth))
    }

    @Test
    fun legacyDaysBecomeAnAnchorOnOrAfterTheMigrationDate() {
        val dueNextMonthAnchor = requireNotNull(
            BillingCycleCalculator.anchorFromLegacyDays(
                closingDay = 20,
                dueDay = 15,
                today = LocalDate.of(2026, 11, 26),
            ),
        )
        assertEquals(LocalDate.of(2026, 12, 20), dueNextMonthAnchor.closingDate)
        assertEquals(LocalDate.of(2027, 1, 15), dueNextMonthAnchor.dueDate)
        assertTrue(dueNextMonthAnchor.isValid)

        val dueSameMonthAnchor = requireNotNull(
            BillingCycleCalculator.anchorFromLegacyDays(
                closingDay = 20,
                dueDay = 25,
                today = LocalDate.of(2026, 11, 26),
            ),
        )
        assertEquals(LocalDate.of(2026, 12, 20), dueSameMonthAnchor.closingDate)
        assertEquals(LocalDate.of(2026, 12, 25), dueSameMonthAnchor.dueDate)

        val monthEndAnchor = requireNotNull(
            BillingCycleCalculator.anchorFromLegacyDays(
                closingDay = 31,
                dueDay = 31,
                today = LocalDate.of(2027, 2, 15),
            ),
        )
        assertEquals(LocalDate.of(2027, 2, 28), monthEndAnchor.closingDate)
        assertEquals(LocalDate.of(2027, 3, 31), monthEndAnchor.dueDate)
    }

    @Test
    fun legacyDaysThatAreMissingOrInvalidLeaveTheWalletUnconfigured() {
        assertNull(BillingCycleCalculator.anchorFromLegacyDays(null, 15, LocalDate.of(2026, 11, 26)))
        assertNull(BillingCycleCalculator.anchorFromLegacyDays(20, null, LocalDate.of(2026, 11, 26)))
        assertNull(BillingCycleCalculator.anchorFromLegacyDays(0, 15, LocalDate.of(2026, 11, 26)))
        assertNull(BillingCycleCalculator.anchorFromLegacyDays(20, 32, LocalDate.of(2026, 11, 26)))
    }

    @Test
    fun dayHelperClampsToTheMonthLength() {
        assertEquals(
            LocalDate.of(2026, 2, 28),
            BillingCycleCalculator.firstClosingForDayOnOrAfter(
                LocalDate.of(2026, 2, 1),
                closingDay = 31,
            ),
        )
        assertEquals(
            LocalDate.of(2026, 3, 31),
            BillingCycleCalculator.firstClosingForDayOnOrAfter(
                LocalDate.of(2026, 3, 1),
                closingDay = 31,
            ),
        )
    }
}
