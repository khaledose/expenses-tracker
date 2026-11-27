package com.expensetracker.domain.billing

import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class InvoiceScheduleTest {

    private val today = LocalDate.of(2026, 11, 26)

    private val anchor = BillingAnchor(startDay = 21, cycleDays = 31)

    @Test
    fun availableCyclesListsCurrentThenPrevious() {
        val cycles = InvoiceSchedule.availableCycles(anchor, today)

        assertEquals(2, cycles.size)
        assertEquals(LocalDate.of(2026, 11, 21), cycles[0].periodStart)
        assertEquals(LocalDate.of(2026, 12, 21), cycles[0].periodEndInclusive)
        assertEquals(LocalDate.of(2026, 10, 21), cycles[1].periodStart)
        assertEquals(LocalDate.of(2026, 11, 20), cycles[1].periodEndInclusive)
    }

    @Test
    fun missingOrInvalidAnchorsProduceNoCycles() {
        assertTrue(InvoiceSchedule.availableCycles(null, today).isEmpty())
        assertTrue(
            InvoiceSchedule.availableCycles(
                BillingAnchor(startDay = 32, cycleDays = 31),
                today,
            ).isEmpty(),
        )
        assertTrue(
            InvoiceSchedule.availableCycles(
                BillingAnchor(startDay = 21, cycleDays = 61),
                today,
            ).isEmpty(),
        )
    }

    @Test
    fun reminderFiresThreeAndOneDaysBeforeTheCycleEnd() {
        val threeDays = requireNotNull(
            InvoiceSchedule.reminderFor(anchor, LocalDate.of(2026, 12, 18)),
        )
        val oneDay = requireNotNull(
            InvoiceSchedule.reminderFor(anchor, LocalDate.of(2026, 12, 20)),
        )

        assertEquals(3, threeDays.daysUntil)
        assertEquals(LocalDate.of(2026, 12, 21), threeDays.cycle.dueDate)
        assertEquals(LocalDate.of(2026, 11, 21), threeDays.cycle.periodStart)
        assertEquals(1, oneDay.daysUntil)
        assertEquals(LocalDate.of(2026, 12, 21), oneDay.cycle.dueDate)
    }

    @Test
    fun reminderIsSilentOnOtherDays() {
        assertNull(InvoiceSchedule.reminderFor(anchor, LocalDate.of(2026, 12, 19)))
        assertNull(InvoiceSchedule.reminderFor(anchor, LocalDate.of(2026, 12, 21)))
        assertNull(InvoiceSchedule.reminderFor(anchor, LocalDate.of(2026, 12, 22)))
    }

    @Test
    fun shortCycleRemindsInsideTheGapBeforeTheNextStart() {
        // Start 1 / length 2: due 2 Dec, so the 3-day window is 29 Nov, before
        // the next cycle starts.
        val short = BillingAnchor(startDay = 1, cycleDays = 2)
        val threeDays = requireNotNull(
            InvoiceSchedule.reminderFor(short, LocalDate.of(2026, 11, 29)),
        )
        val oneDay = requireNotNull(
            InvoiceSchedule.reminderFor(short, LocalDate.of(2026, 12, 1)),
        )

        assertEquals(3, threeDays.daysUntil)
        assertEquals(LocalDate.of(2026, 12, 2), threeDays.cycle.dueDate)
        assertEquals(LocalDate.of(2026, 12, 1), threeDays.cycle.periodStart)
        assertEquals(1, oneDay.daysUntil)
        assertEquals(LocalDate.of(2026, 12, 2), oneDay.cycle.dueDate)

        assertNull(InvoiceSchedule.reminderFor(short, LocalDate.of(2026, 11, 30)))
        assertNull(InvoiceSchedule.reminderFor(short, LocalDate.of(2026, 12, 2)))
    }

    @Test
    fun reminderHandlesYearBoundaryAndMonthEndClamp() {
        val january = requireNotNull(
            InvoiceSchedule.reminderFor(anchor, LocalDate.of(2027, 1, 17)),
        )
        val clamped = requireNotNull(
            InvoiceSchedule.reminderFor(
                BillingAnchor(startDay = 31, cycleDays = 1),
                LocalDate.of(2027, 2, 25),
            ),
        )

        assertEquals(LocalDate.of(2027, 1, 20), january.cycle.dueDate)
        assertEquals(3, january.daysUntil)
        assertEquals(LocalDate.of(2027, 2, 28), clamped.cycle.dueDate)
        assertEquals(3, clamped.daysUntil)
        assertEquals(LocalDate.of(2027, 2, 28), clamped.cycle.periodStart)
    }

    @Test
    fun reminderRequiresAValidAnchor() {
        assertNull(InvoiceSchedule.reminderFor(null, LocalDate.of(2026, 12, 18)))
        assertNull(
            InvoiceSchedule.reminderFor(
                BillingAnchor(startDay = 0, cycleDays = 31),
                LocalDate.of(2026, 12, 18),
            ),
        )
    }

    @Test
    fun labelsUseFullDatesAndTheCycleEndIsTheDueDate() {
        val cycle = requireNotNull(BillingCycleCalculator.cycleFor(anchor, today))

        assertEquals("21 Nov 2026 - 21 Dec 2026", BillingCycleText.periodLabel(cycle))
        assertEquals("Due 21 Dec 2026", BillingCycleText.dueLabel(cycle))
        assertEquals("Closes 21 Dec 2026", BillingCycleText.closingLabel(cycle))
        assertEquals("21 Nov 2026 - 21 Dec 2026", BillingCycleText.walletLabel(cycle))
        assertEquals(
            "21 Nov 2026 - 21 Dec 2026 · due 21 Dec 2026",
            BillingCycleText.previewLabel(cycle),
        )
    }
}
