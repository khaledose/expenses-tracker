package com.expensetracker.domain.billing

import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Locale

/** A statement due within the reminder window. */
data class InvoiceReminder(
    val cycle: BillingCycle,
    val daysUntil: Int,
)

/**
 * Pure scheduling rules shared by the invoice filter and the daily reminder
 * pass.
 *
 * - The filter offers the ongoing cycle and the one that just closed.
 * - Reminders use the most recently closed cycle because that is the statement
 *   whose due date is approaching; see [BillingCycleCalculator.lastClosedCycle].
 * - Only 3-day and 1-day offsets notify. The coordinator owns dedupe, toggles,
 *   permission, and copy.
 */
object InvoiceSchedule {

    val REMINDER_DAYS_BEFORE: Set<Int> = setOf(3, 1)

    /** Current cycle first, then the previous one; empty for invalid days. */
    fun availableCycles(
        closingDay: Int?,
        dueDay: Int?,
        today: LocalDate,
    ): List<BillingCycle> {
        val closing = closingDay?.takeIf { BillingCycleCalculator.isValidDay(it) } ?: return emptyList()
        val due = dueDay?.takeIf { BillingCycleCalculator.isValidDay(it) } ?: return emptyList()
        val current = BillingCycleCalculator.cycleFor(
            closingDay = closing,
            dueDay = due,
            date = today,
        ) ?: return emptyList()
        val previous = BillingCycleCalculator.previousCycle(current) ?: return listOf(current)
        return listOf(current, previous)
    }

    /**
     * The single reminder that should fire on [today], or null. There can never
     * be two simultaneous reminders for one card because only the last closed
     * cycle can be 1 or 3 days from its due date.
     */
    fun reminderFor(
        closingDay: Int?,
        dueDay: Int?,
        today: LocalDate,
    ): InvoiceReminder? {
        val closing = closingDay?.takeIf { BillingCycleCalculator.isValidDay(it) } ?: return null
        val due = dueDay?.takeIf { BillingCycleCalculator.isValidDay(it) } ?: return null
        val cycle = BillingCycleCalculator.lastClosedCycle(
            closingDay = closing,
            dueDay = due,
            date = today,
        ) ?: return null
        val daysUntil = ChronoUnit.DAYS.between(today, cycle.dueDate).toInt()
        return if (daysUntil in REMINDER_DAYS_BEFORE) {
            InvoiceReminder(cycle = cycle, daysUntil = daysUntil)
        } else {
            null
        }
    }
}

/** Display labels for statement chips; dates only, tabular money stays elsewhere. */
object BillingCycleText {

    private val DAY_MONTH = DateTimeFormatter.ofPattern("d MMM", Locale.US)
    private val DAY_MONTH_YEAR = DateTimeFormatter.ofPattern("d MMM yyyy", Locale.US)

    /** "21 Oct - 20 Nov", short enough for a filter chip. */
    fun periodLabel(cycle: BillingCycle): String =
        "${cycle.periodStart.format(DAY_MONTH)} - ${cycle.periodEndInclusive.format(DAY_MONTH)}"

    /** "Due 15 Dec 2026". */
    fun dueLabel(cycle: BillingCycle): String = "Due ${cycle.dueDate.format(DAY_MONTH_YEAR)}"
}
