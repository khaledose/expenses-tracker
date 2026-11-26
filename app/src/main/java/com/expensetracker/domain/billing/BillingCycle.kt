package com.expensetracker.domain.billing

import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.time.temporal.ChronoUnit

/**
 * The user-configured credit-card statement anchor.
 *
 * [closingDate] is the statement close the user picked and [dueDate] is the
 * payment date for that same statement. A pair is valid only when the due date
 * is strictly after the closing date. The cycle repeats monthly from these two
 * dates; the day-of-month is remembered, not the month, so a card anchored on
 * the 31st closes on 28 February and returns to 31 March.
 */
data class BillingAnchor(
    val closingDate: LocalDate,
    val dueDate: LocalDate,
) {
    val isValid: Boolean get() = dueDate.isAfter(closingDate)
}

/**
 * One credit-card statement window in the bank-local calendar.
 *
 * [periodStart] and [periodEndInclusive] are inclusive dates. The convenience
 * instant accessors expose the same window as a half-open
 * `[start, endExclusive)` range, which is what SQL queries and transaction
 * timestamps use. [dueDate] is always strictly after [closingDate] and
 * [periodEndInclusive].
 *
 * The data class is pure: it has no clock, no database, and no Android
 * dependency.
 */
data class BillingCycle(
    val closingDate: LocalDate,
    val dueDate: LocalDate,
    val periodStart: LocalDate,
    val periodEndInclusive: LocalDate,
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
 * Pure monthly statement math for a credit card anchored on full dates.
 *
 * Both the closing day and the due day are remembered as day-of-month values
 * taken from the anchor, so month-end clamping is **sticky**: an anchor on
 * 31 January closes on 28 February and then on 31 March, never 28 March.
 * The whole-month offset between the anchor closing and anchor due is
 * preserved, so `20 Nov -> 15 Dec` stays due in the following month while
 * `20 Nov -> 25 Nov` stays in the same month.
 *
 * Invalid or incomplete anchors return `null`/empty lists; callers treat that
 * as "billing is not configured".
 */
object BillingCycleCalculator {

    /** Bank-local calendar used for every statement date. */
    val BANK_ZONE: ZoneId = ZoneId.of("Africa/Cairo")

    const val MIN_DAY: Int = 1
    const val MAX_DAY: Int = 31

    fun isValidDay(day: Int?): Boolean = day != null && day in MIN_DAY..MAX_DAY

    /** True when [anchor] exists and its due date is after its closing date. */
    fun isValidAnchor(anchor: BillingAnchor?): Boolean = anchor?.isValid == true

    /**
     * The ongoing cycle: the next closing on or after [date]. Returns null for
     * a missing or invalid anchor.
     */
    fun cycleFor(anchor: BillingAnchor?, date: LocalDate): BillingCycle? {
        if (!isValidAnchor(anchor)) return null
        val closing = firstClosingOnOrAfter(requireNotNull(anchor), date)
        return cycleEndingOn(anchor, closing)
    }

    /**
     * The most recently closed cycle relative to [date].
     *
     * Reminders use this cycle in addition to the ongoing one: with a closing
     * on the 20th and a due date on the 25th, the invoice for the period
     * ending 20 Nov is due 25 Nov, while 22 Nov already sits inside the next
     * statement period.
     */
    fun lastClosedCycle(anchor: BillingAnchor?, date: LocalDate): BillingCycle? {
        if (!isValidAnchor(anchor)) return null
        val closing = lastClosingOnOrBefore(requireNotNull(anchor), date)
        return cycleEndingOn(anchor, closing)
    }

    /** The cycle that closes on [closingDate]. */
    fun cycleEndingOn(anchor: BillingAnchor, closingDate: LocalDate): BillingCycle? {
        if (!anchor.isValid) return null
        val previousClosing = previousClosingOf(anchor, closingDate)
        return BillingCycle(
            closingDate = closingDate,
            dueDate = dueDateFor(anchor, closingDate),
            periodStart = previousClosing.plusDays(1),
            periodEndInclusive = closingDate,
        )
    }

    /** The cycle immediately before [cycle], used by the filter's two chips. */
    fun previousCycle(anchor: BillingAnchor, cycle: BillingCycle): BillingCycle? {
        if (!anchor.isValid) return null
        return cycleEndingOn(
            anchor = anchor,
            closingDate = previousClosingOf(anchor, cycle.periodEndInclusive),
        )
    }

    /** First closing date on or after [date], clamped to the month length. */
    fun firstClosingOnOrAfter(anchor: BillingAnchor, date: LocalDate): LocalDate {
        val day = anchor.closingDate.dayOfMonth
        val candidate = date.withClampedDay(day)
        return if (candidate.isBefore(date)) {
            date.plusMonths(1).withClampedDay(day)
        } else {
            candidate
        }
    }

    /** Last closing date on or before [date], clamped to the month length. */
    fun lastClosingOnOrBefore(anchor: BillingAnchor, date: LocalDate): LocalDate {
        val day = anchor.closingDate.dayOfMonth
        val candidate = date.withClampedDay(day)
        return if (candidate.isAfter(date)) {
            date.minusMonths(1).withClampedDay(day)
        } else {
            candidate
        }
    }

    /** Closing date of the previous month for a cycle ending on [closingDate]. */
    fun previousClosingOf(anchor: BillingAnchor, closingDate: LocalDate): LocalDate =
        closingDate.minusMonths(1).withClampedDay(anchor.closingDate.dayOfMonth)

    /**
     * Due date for a closing on [closingDate]. The anchor's whole-month offset
     * and due day-of-month are preserved, with month-end clamping. A same-month
     * due date that would clamp onto the closing date rolls forward one month
     * so the due date always stays strictly after the close.
     */
    fun dueDateFor(anchor: BillingAnchor, closingDate: LocalDate): LocalDate {
        val monthOffset = anchorMonthOffset(anchor)
        val dueDay = anchor.dueDate.dayOfMonth
        val candidate = closingDate.plusMonths(monthOffset.toLong()).withClampedDay(dueDay)
        return if (candidate.isAfter(closingDate)) {
            candidate
        } else {
            closingDate.plusMonths(monthOffset + 1L).withClampedDay(dueDay)
        }
    }

    /**
     * Builds an anchor from the pre-v5 day-of-month fields.
     *
     * The closing date is the first occurrence on or after [today]; the due
     * date is the next occurrence of [dueDay] strictly after that closing,
     * matching the old calculator's rule. Either day being missing or outside
     * `1..31` returns null so the wallet stays "Needs setup".
     */
    fun anchorFromLegacyDays(
        closingDay: Int?,
        dueDay: Int?,
        today: LocalDate,
    ): BillingAnchor? {
        if (!isValidDay(closingDay) || !isValidDay(dueDay)) return null
        val closing = firstClosingForDayOnOrAfter(today, closingDay!!)
        val due = nextDueAfter(closing, dueDay!!)
        return BillingAnchor(closingDate = closing, dueDate = due)
    }

    /**
     * First occurrence of [closingDay] on or after [date], clamped to the
     * month length. Kept separate from the anchor overload for the migration
     * backfill, which starts from two day numbers rather than a date pair.
     */
    fun firstClosingForDayOnOrAfter(date: LocalDate, closingDay: Int): LocalDate {
        val candidate = date.withClampedDay(closingDay)
        return if (candidate.isBefore(date)) {
            date.plusMonths(1).withClampedDay(closingDay)
        } else {
            candidate
        }
    }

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

    private fun anchorMonthOffset(anchor: BillingAnchor): Int = ChronoUnit.MONTHS.between(
        YearMonth.from(anchor.closingDate),
        YearMonth.from(anchor.dueDate),
    ).toInt()

    /** Clamps [day] into the real length of the receiver's month. */
    private fun LocalDate.withClampedDay(day: Int): LocalDate {
        val month = YearMonth.from(this)
        return month.atDay(day.coerceIn(MIN_DAY, month.lengthOfMonth()))
    }
}
