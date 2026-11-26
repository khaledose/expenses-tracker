package com.expensetracker.domain.billing

import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class InvoiceScheduleTest {

    private val today = LocalDate.of(2026, 11, 26)

    private val dueNextMonth = BillingAnchor(
        closingDate = LocalDate.of(2026, 11, 20),
        dueDate = LocalDate.of(2026, 12, 15),
    )

    private val dueSameMonth = BillingAnchor(
        closingDate = LocalDate.of(2026, 11, 20),
        dueDate = LocalDate.of(2026, 11, 25),
    )

    private val dueJustAfterClosing = BillingAnchor(
        closingDate = LocalDate.of(2026, 11, 20),
        dueDate = LocalDate.of(2026, 11, 21),
    )

    @Test
    fun availableCyclesListsCurrentThenPrevious() {
        val cycles = InvoiceSchedule.availableCycles(dueNextMonth, today)

        assertEquals(2, cycles.size)
        assertEquals(LocalDate.of(2026, 11, 21), cycles[0].periodStart)
        assertEquals(LocalDate.of(2026, 12, 20), cycles[0].periodEndInclusive)
        assertEquals(LocalDate.of(2026, 10, 21), cycles[1].periodStart)
        assertEquals(LocalDate.of(2026, 11, 20), cycles[1].periodEndInclusive)
    }

    @Test
    fun missingOrInvalidAnchorsProduceNoCycles() {
        assertTrue(InvoiceSchedule.availableCycles(null, today).isEmpty())
        assertTrue(
            InvoiceSchedule.availableCycles(
                BillingAnchor(
                    closingDate = LocalDate.of(2026, 11, 20),
                    dueDate = LocalDate.of(2026, 11, 20),
                ),
                today,
            ).isEmpty(),
        )
    }

    @Test
    fun reminderFiresThreeDaysBeforeDueForDueAfterClosing() {
        val reminder = requireNotNull(
            InvoiceSchedule.reminderFor(dueSameMonth, LocalDate.of(2026, 11, 22)),
        )

        assertEquals(3, reminder.daysUntil)
        assertEquals(LocalDate.of(2026, 11, 25), reminder.cycle.dueDate)
    }

    @Test
    fun reminderFiresThreeAndOneDaysBeforeDueForDueBeforeClosing() {
        val threeDays = requireNotNull(
            InvoiceSchedule.reminderFor(dueNextMonth, LocalDate.of(2026, 12, 12)),
        )
        val oneDay = requireNotNull(
            InvoiceSchedule.reminderFor(dueNextMonth, LocalDate.of(2026, 12, 14)),
        )

        assertEquals(3, threeDays.daysUntil)
        assertEquals(LocalDate.of(2026, 12, 15), threeDays.cycle.dueDate)
        assertEquals(1, oneDay.daysUntil)
        assertEquals(LocalDate.of(2026, 12, 15), oneDay.cycle.dueDate)
    }

    @Test
    fun reminderIsSilentOnOtherDays() {
        assertNull(InvoiceSchedule.reminderFor(dueNextMonth, LocalDate.of(2026, 12, 13)))
        assertNull(InvoiceSchedule.reminderFor(dueNextMonth, LocalDate.of(2026, 12, 15)))
        assertNull(InvoiceSchedule.reminderFor(dueNextMonth, LocalDate.of(2026, 12, 16)))
    }

    @Test
    fun reminderBeforeTheCloseUsesTheCurrentCycleWhenDueIsJustAfterClosing() {
        // Closing 20 / due 21 puts the 3-day reminder on the 18th, before the
        // statement closes. The current cycle must be considered, not only the
        // previously closed one.
        val threeDays = requireNotNull(
            InvoiceSchedule.reminderFor(dueJustAfterClosing, LocalDate.of(2026, 11, 18)),
        )
        val oneDay = requireNotNull(
            InvoiceSchedule.reminderFor(dueJustAfterClosing, LocalDate.of(2026, 11, 20)),
        )

        assertEquals(3, threeDays.daysUntil)
        assertEquals(LocalDate.of(2026, 11, 21), threeDays.cycle.dueDate)
        assertEquals(LocalDate.of(2026, 10, 21), threeDays.cycle.periodStart)
        assertEquals(LocalDate.of(2026, 11, 20), threeDays.cycle.periodEndInclusive)
        assertEquals(1, oneDay.daysUntil)
        assertEquals(LocalDate.of(2026, 11, 21), oneDay.cycle.dueDate)

        assertNull(InvoiceSchedule.reminderFor(dueJustAfterClosing, LocalDate.of(2026, 11, 19)))
        assertNull(InvoiceSchedule.reminderFor(dueJustAfterClosing, LocalDate.of(2026, 11, 21)))
    }

    @Test
    fun reminderHandlesYearBoundaryAndMonthEndClamp() {
        val december = requireNotNull(
            InvoiceSchedule.reminderFor(dueNextMonth, LocalDate.of(2027, 1, 12)),
        )
        val february = requireNotNull(
            InvoiceSchedule.reminderFor(
                BillingAnchor(
                    closingDate = LocalDate.of(2027, 1, 20),
                    dueDate = LocalDate.of(2027, 1, 31),
                ),
                LocalDate.of(2027, 2, 25),
            ),
        )
        val clampedClose = requireNotNull(
            InvoiceSchedule.reminderFor(
                BillingAnchor(
                    closingDate = LocalDate.of(2027, 1, 31),
                    dueDate = LocalDate.of(2027, 2, 1),
                ),
                LocalDate.of(2027, 2, 26),
            ),
        )

        assertEquals(LocalDate.of(2027, 1, 15), december.cycle.dueDate)
        assertEquals(LocalDate.of(2027, 2, 28), february.cycle.dueDate)
        assertEquals(LocalDate.of(2027, 3, 1), clampedClose.cycle.dueDate)
        assertEquals(3, clampedClose.daysUntil)
        assertEquals(LocalDate.of(2027, 2, 28), clampedClose.cycle.periodEndInclusive)
    }

    @Test
    fun reminderRequiresAValidAnchor() {
        assertNull(InvoiceSchedule.reminderFor(null, LocalDate.of(2026, 12, 12)))
        assertNull(
            InvoiceSchedule.reminderFor(
                BillingAnchor(
                    closingDate = LocalDate.of(2026, 11, 20),
                    dueDate = LocalDate.of(2026, 11, 20),
                ),
                LocalDate.of(2026, 12, 12),
            ),
        )
    }

    @Test
    fun labelsUseFullDates() {
        val cycle = requireNotNull(
            BillingCycleCalculator.cycleFor(dueNextMonth, today),
        )

        assertEquals("21 Nov 2026 - 20 Dec 2026", BillingCycleText.periodLabel(cycle))
        assertEquals("Due 15 Jan 2027", BillingCycleText.dueLabel(cycle))
        assertEquals("Closes 20 Dec 2026", BillingCycleText.closingLabel(cycle))
        assertEquals(
            "Closes 20 Dec 2026 · due 15 Jan 2027",
            BillingCycleText.walletLabel(cycle),
        )
    }
}
