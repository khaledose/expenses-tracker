package com.expensetracker.domain.billing

import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId

/**
 * One credit-card statement window in the bank-local calendar.
 *
 * [periodStart] and [periodEndInclusive] are inclusive dates. The convenience
 * instant accessors expose the same window as a half-open
 * `[start, endExclusive)` range, which is what SQL queries and transaction
 * timestamps use. [dueDate] is always strictly after [periodEndInclusive].
 *
 * The data class is pure: it has no clock, no database, and no Android
 * dependency.
 */
data class BillingCycle(
    val closingDay: Int,
    val dueDay: Int,
    val periodStart: LocalDate,
    val periodEndInclusive: LocalDate,
    val dueDate: LocalDate,
) {
    val periodStartInstant: Instant
        get() = periodStart.atStartOfDay(BillingCycleCalculator.BANK_ZONE).toInstant()

    val periodEndExclusiveInstant: Instant
        get() = periodEndInclusive.plusDays(1)
            .atStartOfDay(BillingCycleCalculator.BANK_ZONE)
            .toInstant()

    val dueInstant: Instant
        get() = dueDate.atStartOfDay(BillingCycleCalculator.BANK_ZONE).toInstant()

    /** Stable statement identity for logs, labels, and traversal in tests. */
    val periodKey: String
        get() = "$periodStart..$periodEndInclusive"
}

/**
 * Pure closing/due-date math for a credit card.
 *
 * A closing day is the last day of the statement period; the next period starts
 * the following day. A due day is the next occurrence of that day-of-month
 * **strictly after** the closing date, so closing 20 / due 15 lands on the next
 * month's 15th and closing 20 / due 25 lands on the same month's 25th. Both
 * values are clamped to the real length of the month, so day 31 becomes 28 or
 * 29 in February.
 */
object BillingCycleCalculator {

    /** Bank-local calendar used for every statement date. */
    val BANK_ZONE: ZoneId = ZoneId.of("Africa/Cairo")

    const val MIN_DAY: Int = 1
    const val MAX_DAY: Int = 31

    fun isValidDay(day: Int?): Boolean = day != null && day in MIN_DAY..MAX_DAY

    /**
     * The cycle containing [date].
     *
     * Returns null when either billing day is outside `1..31`; callers must
     * treat that as "billing is not configured".
     */
    fun cycleFor(
        closingDay: Int,
        dueDay: Int,
        date: LocalDate,
    ): BillingCycle? {
        if (!isValidDay(closingDay) || !isValidDay(dueDay)) return null
        val closing = firstClosingOnOrAfter(date, closingDay)
        return cycleEndingOn(closingDay, dueDay, closing)
    }

    /**
     * The most recently closed cycle relative to [date].
     *
     * Reminders use this cycle, not the cycle containing [date]: with closing
     * 20 / due 25, the invoice for the period ending 20 Nov is due 25 Nov, and
     * the 3-day reminder on 22 Nov falls inside the *next* statement period.
     */
    fun lastClosedCycle(
        closingDay: Int,
        dueDay: Int,
        date: LocalDate,
    ): BillingCycle? {
        if (!isValidDay(closingDay) || !isValidDay(dueDay)) return null
        val closing = lastClosingOnOrBefore(date, closingDay)
        return cycleEndingOn(closingDay, dueDay, closing)
    }

    /** The cycle that closes on [closingDate]. */
    fun cycleEndingOn(
        closingDay: Int,
        dueDay: Int,
        closingDate: LocalDate,
    ): BillingCycle? {
        if (!isValidDay(closingDay) || !isValidDay(dueDay)) return null
        val previousClosing = previousClosingOf(closingDate, closingDay)
        return BillingCycle(
            closingDay = closingDay,
            dueDay = dueDay,
            periodStart = previousClosing.plusDays(1),
            periodEndInclusive = closingDate,
            dueDate = nextDueAfter(closingDate, dueDay),
        )
    }

    /** The cycle immediately before [cycle], used by the filter's two chips. */
    fun previousCycle(cycle: BillingCycle): BillingCycle? =
        cycleEndingOn(
            closingDay = cycle.closingDay,
            dueDay = cycle.dueDay,
            closingDate = previousClosingOf(
                closingDate = cycle.periodEndInclusive,
                closingDay = cycle.closingDay,
            ),
        )

    /** First closing date on or after [date], clamped to the month length. */
    fun firstClosingOnOrAfter(date: LocalDate, closingDay: Int): LocalDate {
        val candidate = date.withClampedDay(closingDay)
        return if (candidate.isBefore(date)) {
            date.plusMonths(1).withClampedDay(closingDay)
        } else {
            candidate
        }
    }

    /** Last closing date on or before [date], clamped to the month length. */
    fun lastClosingOnOrBefore(date: LocalDate, closingDay: Int): LocalDate {
        val candidate = date.withClampedDay(closingDay)
        return if (candidate.isAfter(date)) {
            date.minusMonths(1).withClampedDay(closingDay)
        } else {
            candidate
        }
    }

    /** Closing date of the previous month for a cycle ending on [closingDate]. */
    fun previousClosingOf(closingDate: LocalDate, closingDay: Int): LocalDate =
        closingDate.minusMonths(1).withClampedDay(closingDay)

    /**
     * Next occurrence of [dueDay] strictly after [closingDate]. A candidate
     * that clamps back onto the closing date (for example closing 31 / due 31
     * in February) is rejected and rolled into the following month.
     */
    fun nextDueAfter(closingDate: LocalDate, dueDay: Int): LocalDate {
        val sameMonth = closingDate.withClampedDay(dueDay)
        return if (sameMonth.isAfter(closingDate)) {
            sameMonth
        } else {
            closingDate.plusMonths(1).withClampedDay(dueDay)
        }
    }

    /** Clamps [day] into the real length of the receiver's month. */
    private fun LocalDate.withClampedDay(day: Int): LocalDate {
        val month = YearMonth.from(this)
        return month.atDay(day.coerceIn(MIN_DAY, month.lengthOfMonth()))
    }
}
