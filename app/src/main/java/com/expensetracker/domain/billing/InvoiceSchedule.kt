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
 *   when the due date is just after the closing date (20 Nov closing / 21 Nov
 *   due), the 3-day and 1-day window falls **before** the close, so looking
 *   only at the last closed cycle would miss it. The earliest future due date
 *   in the 3/1-day window wins.
 * - The coordinator owns dedupe, toggles, permission, and copy.
 */
object InvoiceSchedule {

    val REMINDER_DAYS_BEFORE: Set<Int> = setOf(3, 1)

    /** Ongoing cycle first, then the previous one; empty for invalid anchors. */
    fun availableCycles(
        anchor: BillingAnchor?,
        today: LocalDate,
    ): List<BillingCycle> {
        if (!BillingCycleCalculator.isValidAnchor(anchor)) return emptyList()
        val current = BillingCycleCalculator.cycleFor(anchor, today) ?: return emptyList()
        val previous = BillingCycleCalculator.previousCycle(requireNotNull(anchor), current)
            ?: return listOf(current)
        return listOf(current, previous)
    }

    /**
     * The single reminder that should fire on [today], or null.
     *
     * Only a due date on or after today can be 1 or 3 days away; the two
     * candidate cycles are a month apart, so at most one can match.
     */
    fun reminderFor(
        anchor: BillingAnchor?,
        today: LocalDate,
    ): InvoiceReminder? {
        if (!BillingCycleCalculator.isValidAnchor(anchor)) return null
        val candidates = listOfNotNull(
            BillingCycleCalculator.lastClosedCycle(anchor, today),
            BillingCycleCalculator.cycleFor(anchor, today),
        ).distinct()

        return candidates
            .map { cycle -> cycle to ChronoUnit.DAYS.between(today, cycle.dueDate).toInt() }
            .filter { (_, daysUntil) -> daysUntil in REMINDER_DAYS_BEFORE }
            .minByOrNull { (_, daysUntil) -> daysUntil }
            ?.let { (cycle, daysUntil) -> InvoiceReminder(cycle = cycle, daysUntil = daysUntil) }
    }
}

/** Display labels for statement chips; dates are always full dates. */
object BillingCycleText {

    private val FULL_DATE = DateTimeFormatter.ofPattern("d MMM yyyy", Locale.US)

    /** "21 Oct 2026 - 20 Nov 2026". */
    fun periodLabel(cycle: BillingCycle): String =
        "${cycle.periodStart.format(FULL_DATE)} - ${cycle.periodEndInclusive.format(FULL_DATE)}"

    /** "Due 15 Dec 2026". */
    fun dueLabel(cycle: BillingCycle): String = "Due ${cycle.dueDate.format(FULL_DATE)}"

    /** "Closes 20 Nov 2026". */
    fun closingLabel(cycle: BillingCycle): String =
        "Closes ${cycle.closingDate.format(FULL_DATE)}"

    /** "Closes 20 Nov 2026 · due 25 Nov 2026", used by only the Profiles row for now. */
    fun walletLabel(cycle: BillingCycle): String =
        "${closingLabel(cycle)} · due ${cycle.dueDate.format(FULL_DATE)}"
}
