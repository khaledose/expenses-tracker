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
 * - Reminders check both the last closed cycle and the cycle containing today:
 *   when the due day is just after the closing day (closing 20 / due 21), the
 *   3-day and 1-day window falls **before** the close, so looking only at the
 *   last closed cycle would miss it. The earliest future due date in the
 *   3/1-day window wins.
 * - The coordinator owns dedupe, toggles, permission, and copy.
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
     * The single reminder that should fire on [today], or null.
     *
     * Only a due date on or after today can be 1 or 3 days away; the two
     * candidate cycles are a month apart, so at most one can match.
     */
    fun reminderFor(
        closingDay: Int?,
        dueDay: Int?,
        today: LocalDate,
    ): InvoiceReminder? {
        val closing = closingDay?.takeIf { BillingCycleCalculator.isValidDay(it) } ?: return null
        val due = dueDay?.takeIf { BillingCycleCalculator.isValidDay(it) } ?: return null
        val candidates = listOfNotNull(
            BillingCycleCalculator.lastClosedCycle(closing, due, today),
            BillingCycleCalculator.cycleFor(closing, due, today),
        ).distinct()

        return candidates
            .map { cycle -> cycle to ChronoUnit.DAYS.between(today, cycle.dueDate).toInt() }
            .filter { (_, daysUntil) -> daysUntil in REMINDER_DAYS_BEFORE }
            .minByOrNull { (_, daysUntil) -> daysUntil }
            ?.let { (cycle, daysUntil) -> InvoiceReminder(cycle = cycle, daysUntil = daysUntil) }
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
