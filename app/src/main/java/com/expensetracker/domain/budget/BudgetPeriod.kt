package com.expensetracker.domain.budget

import com.expensetracker.domain.model.Budget
import com.expensetracker.domain.model.BudgetPeriodType
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import java.time.temporal.TemporalAdjusters

/**
 * Bank-local budget calendar. D8 defines every period in Africa/Cairo wall-clock
 * time: a transaction that arrives at 22:30 UTC on 29 November belongs to
 * 30 November locally, and a period's spend window is
 * `[start 00:00, dayAfterEnd 00:00)` in this zone so DST days are never
 * mis-sized.
 */
object BudgetCalendar {

    val BANK_ZONE: ZoneId = ZoneId.of("Africa/Cairo")

    /** Today's bank-local date; the only wall clock a budget needs. */
    fun today(): LocalDate = LocalDate.now(BANK_ZONE)

    /** The Cairo calendar date an instant falls on. */
    fun dateOf(instant: Instant): LocalDate = instant.atZone(BANK_ZONE).toLocalDate()

    /** First instant of [date] in Cairo, inclusive. */
    fun startOfDay(date: LocalDate): Instant = date.atStartOfDay(BANK_ZONE).toInstant()
}

/**
 * One concrete budget cycle with inclusive calendar dates.
 *
 * [key] is stable for the cycle and is used as the notification dedupe period,
 * so a re-evaluation in the same cycle is suppressed while the next cycle can
 * notify again.
 */
data class BudgetPeriod(
    val type: BudgetPeriodType,
    val startDate: LocalDate,
    val endDateInclusive: LocalDate,
    val key: String,
) {
    /** Inclusive start instant of the spend window. */
    val startInstant: Instant get() = BudgetCalendar.startOfDay(startDate)

    /** Exclusive end instant of the spend window (the day after the last day). */
    val endExclusiveInstant: Instant
        get() = BudgetCalendar.startOfDay(endDateInclusive.plusDays(1))
}

/**
 * Pure D8 period math. No rollover: each cycle is derived only from the date
 * and the budget's anchor, never from the previous cycle's spend or limits.
 */
object BudgetPeriods {

    /**
     * The cycle that [date] belongs to, or null when the budget has no cycle
     * for that date (an every-N budget before its anchor).
     *
     * A fixed budget always returns its one-off range, even after it ends, so
     * the UI can still show the final spend with an "Ended" label. Callers that
     * alert must check [BudgetMath.progress]'s standing rather than period
     * presence.
     */
    fun periodFor(budget: Budget, date: LocalDate): BudgetPeriod? = when (budget.periodType) {
        BudgetPeriodType.WEEKLY -> {
            val start = date.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
            BudgetPeriod(
                type = BudgetPeriodType.WEEKLY,
                startDate = start,
                endDateInclusive = start.plusDays(6),
                key = "WEEKLY:$start",
            )
        }

        BudgetPeriodType.MONTHLY -> {
            val start = date.withDayOfMonth(1)
            BudgetPeriod(
                type = BudgetPeriodType.MONTHLY,
                startDate = start,
                endDateInclusive = date.with(TemporalAdjusters.lastDayOfMonth()),
                key = "MONTHLY:${start.year}-${start.monthValue.toString().padStart(2, '0')}",
            )
        }

        BudgetPeriodType.EVERY_N_DAYS -> {
            val interval = budget.intervalDays?.takeIf { it > 0 } ?: return null
            if (date.isBefore(budget.startDate)) return null
            val elapsed = ChronoUnit.DAYS.between(budget.startDate, date)
            val index = elapsed / interval
            val start = budget.startDate.plusDays(index * interval)
            BudgetPeriod(
                type = BudgetPeriodType.EVERY_N_DAYS,
                startDate = start,
                endDateInclusive = start.plusDays(interval.toLong() - 1),
                key = "EVERY_${interval}_DAYS:$start",
            )
        }

        BudgetPeriodType.FIXED -> {
            val end = budget.endDate ?: return null
            BudgetPeriod(
                type = BudgetPeriodType.FIXED,
                startDate = budget.startDate,
                endDateInclusive = end,
                key = "FIXED:${budget.startDate}_$end",
            )
        }
    }

    /** Cycle containing the Cairo date of [instant], for transaction-triggered checks. */
    fun periodFor(budget: Budget, at: Instant): BudgetPeriod? =
        periodFor(budget, BudgetCalendar.dateOf(at))

    /** A fixed budget whose last day is before [today]; it does not repeat. */
    fun isEnded(budget: Budget, today: LocalDate): Boolean =
        budget.periodType == BudgetPeriodType.FIXED &&
            budget.endDate?.let { today.isAfter(it) } == true

    /** A fixed or every-N budget whose anchor is still in the future. */
    fun isUpcoming(budget: Budget, today: LocalDate): Boolean = when (budget.periodType) {
        BudgetPeriodType.FIXED -> today.isBefore(budget.startDate)
        BudgetPeriodType.EVERY_N_DAYS -> today.isBefore(budget.startDate)
        BudgetPeriodType.WEEKLY, BudgetPeriodType.MONTHLY -> false
    }
}
