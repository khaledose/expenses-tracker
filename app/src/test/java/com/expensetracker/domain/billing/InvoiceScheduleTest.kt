package com.expensetracker.domain.billing

import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class InvoiceScheduleTest {

    private val today = LocalDate.of(2026, 11, 26)

    @Test
    fun availableCyclesListsCurrentThenPrevious() {
        val cycles = InvoiceSchedule.availableCycles(20, 15, today)

        assertEquals(2, cycles.size)
        assertEquals(LocalDate.of(2026, 11, 21), cycles[0].periodStart)
        assertEquals(LocalDate.of(2026, 12, 20), cycles[0].periodEndInclusive)
        assertEquals(LocalDate.of(2026, 10, 21), cycles[1].periodStart)
        assertEquals(LocalDate.of(2026, 11, 20), cycles[1].periodEndInclusive)
    }

    @Test
    fun missingBillingDaysProduceNoCycles() {
        assertTrue(InvoiceSchedule.availableCycles(null, 15, today).isEmpty())
        assertTrue(InvoiceSchedule.availableCycles(20, null, today).isEmpty())
        assertTrue(InvoiceSchedule.availableCycles(0, 15, today).isEmpty())
    }

    @Test
    fun reminderFiresThreeDaysBeforeDueForDueAfterClosing() {
        val reminder = requireNotNull(
            InvoiceSchedule.reminderFor(20, 25, LocalDate.of(2026, 11, 22)),
        )

        assertEquals(3, reminder.daysUntil)
        assertEquals(LocalDate.of(2026, 11, 25), reminder.cycle.dueDate)
    }

    @Test
    fun reminderFiresThreeAndOneDaysBeforeDueForDueBeforeClosing() {
        val threeDays = requireNotNull(
            InvoiceSchedule.reminderFor(20, 15, LocalDate.of(2026, 12, 12)),
        )
        val oneDay = requireNotNull(
            InvoiceSchedule.reminderFor(20, 15, LocalDate.of(2026, 12, 14)),
        )

        assertEquals(3, threeDays.daysUntil)
        assertEquals(LocalDate.of(2026, 12, 15), threeDays.cycle.dueDate)
        assertEquals(1, oneDay.daysUntil)
        assertEquals(LocalDate.of(2026, 12, 15), oneDay.cycle.dueDate)
    }

    @Test
    fun reminderIsSilentOnOtherDays() {
        assertNull(InvoiceSchedule.reminderFor(20, 15, LocalDate.of(2026, 12, 13)))
        assertNull(InvoiceSchedule.reminderFor(20, 15, LocalDate.of(2026, 12, 15)))
        assertNull(InvoiceSchedule.reminderFor(20, 15, LocalDate.of(2026, 12, 16)))
    }

    @Test
    fun reminderHandlesYearBoundaryAndMonthEndClamp() {
        val december = requireNotNull(
            InvoiceSchedule.reminderFor(20, 15, LocalDate.of(2027, 1, 12)),
        )
        val february = requireNotNull(
            InvoiceSchedule.reminderFor(20, 31, LocalDate.of(2027, 2, 25)),
        )

        assertEquals(LocalDate.of(2027, 1, 15), december.cycle.dueDate)
        assertEquals(LocalDate.of(2027, 2, 28), february.cycle.dueDate)
    }

    @Test
    fun reminderRequiresBothBillingDays() {
        assertNull(InvoiceSchedule.reminderFor(null, 15, LocalDate.of(2026, 12, 12)))
        assertNull(InvoiceSchedule.reminderFor(20, null, LocalDate.of(2026, 12, 12)))
    }

    @Test
    fun labelsAreShortAndReadable() {
        val cycle = requireNotNull(
            BillingCycleCalculator.cycleFor(20, 15, today),
        )

        assertEquals("21 Nov - 20 Dec", BillingCycleText.periodLabel(cycle))
        assertEquals("Due 15 Jan 2027", BillingCycleText.dueLabel(cycle))
    }
}
