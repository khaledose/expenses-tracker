package com.expensetracker.domain.billing

import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.time.temporal.ChronoUnit

/**
 * The user-configured credit-card statement anchor.
 *
 * [startDay] is the day of the month the cycle starts and [cycleDays] is the
 * inclusive length of the cycle. Both are required together. The start day is
 * remembered as a day-of-month value, not a date, so month-end clamping is
 * **sticky**: a start day of 31 starts on 28 February and returns to 31 March.
 *
 * A valid anchor has `startDay in 1..31` and `cycleDays in 1..60`.
 */
data class BillingAnchor(
    val startDay: Int,
    val cycleDays: Int,
) {
    val isValid: Boolean
        get() = startDay in BillingCycleCalculator.MIN_DAY..BillingCycleCalculator.MAX_DAY &&
            cycleDays in BillingCycleCalculator.MIN_CYCLE_DAYS..
            BillingCycleCalculator.MAX_CYCLE_DAYS
}

/**
 * One credit-card statement window in the bank-local calendar.
 *
 * [periodStart] and [periodEndInclusive] are inclusive dates. The convenience
 * instant accessors expose the same window as a half-open
 * `[start, endExclusive)` range, which is what SQL queries and transaction
 * timestamps use.
 *
 * The statement due date is the last day of the cycle, so [closingDate] and
 * [dueDate] both equal [periodEndInclusive]. The names are kept for source
 * compatibility with the filter and reminder code that already speaks in
 * closing/due terms.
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
 * Pure monthly statement math for a credit card anchored on a start day and a
 * cycle length.
 *
 * A cycle starts on [BillingAnchor.startDay] each month, clamped to the real
 * month length and sticky (31 Jan -> 28 Feb -> 31 Mar). It ends
 * [BillingAnchor.cycleDays] - 1 days later, inclusive. That end date is also
 * the statement due date.
 *
 * The current cycle is the one containing today. When the cycle is shorter
 * than the gap to the next monthly start, today can fall after the previous
 * cycle ended; the current cycle is then the next start-based cycle and the
 * previous cycle is the one that just ended.
 *
 * Invalid or incomplete anchors return `null`/empty lists; callers treat that
 * as "billing is not configured".
 */
object BillingCycleCalculator {

    /** Bank-local calendar used for every statement date. */
    val BANK_ZONE: ZoneId = ZoneId.of("Africa/Cairo")

    const val MIN_DAY: Int = 1
    const val MAX_DAY: Int = 31
    const val MIN_CYCLE_DAYS: Int = 1
    const val MAX_CYCLE_DAYS: Int = 60

    fun isValidDay(day: Int?): Boolean = day != null && day in MIN_DAY..MAX_DAY

    fun isValidCycleDays(days: Int?): Boolean =
        days != null && days in MIN_CYCLE_DAYS..MAX_CYCLE_DAYS

    /** True when [anchor] exists and both of its inputs are in range. */
    fun isValidAnchor(anchor: BillingAnchor?): Boolean = anchor?.isValid == true

    /**
     * The cycle that contains [date]. If [date] sits in the gap after the most
     * recent cycle ended, this is the next start-based cycle.
     */
    fun cycleFor(anchor: BillingAnchor?, date: LocalDate): BillingCycle? {
        if (!isValidAnchor(anchor)) return null
        val valid = requireNotNull(anchor)
        val thisMonthStart = startForMonth(valid, YearMonth.from(date))
        val lastStart = if (thisMonthStart.isAfter(date)) {
            startForMonth(valid, YearMonth.from(date).minusMonths(1))
        } else {
            thisMonthStart
        }
        val lastEnd = lastStart.plusDays(valid.cycleDays - 1L)
        val start = if (date.isAfter(lastEnd)) {
            startForMonth(valid, YearMonth.from(lastStart).plusMonths(1))
        } else {
            lastStart
        }
        return cycleStartingOn(valid, start)
    }

    /**
     * The most recently closed cycle relative to [date], i.e. the cycle
     * immediately before the current one. Null when billing is not configured.
     */
    fun lastClosedCycle(anchor: BillingAnchor?, date: LocalDate): BillingCycle? {
        if (!isValidAnchor(anchor)) return null
        val current = cycleFor(anchor, date) ?: return null
        return previousCycle(requireNotNull(anchor), current)
    }

    /** The cycle that starts on [startDate]. */
    fun cycleStartingOn(anchor: BillingAnchor, startDate: LocalDate): BillingCycle? {
        if (!anchor.isValid) return null
        val end = startDate.plusDays(anchor.cycleDays - 1L)
        return BillingCycle(
            closingDate = end,
            dueDate = end,
            periodStart = startDate,
            periodEndInclusive = end,
        )
    }

    /** The cycle immediately before [cycle], used by the filter's two chips. */
    fun previousCycle(anchor: BillingAnchor, cycle: BillingCycle): BillingCycle? {
        if (!anchor.isValid) return null
        val previousMonth = YearMonth.from(cycle.periodStart).minusMonths(1)
        return cycleStartingOn(anchor, startForMonth(anchor, previousMonth))
    }

    /** First start date on or after [date], clamped to the month length. */
    fun firstStartOnOrAfter(anchor: BillingAnchor, date: LocalDate): LocalDate {
        val candidate = startForMonth(anchor, YearMonth.from(date))
        return if (candidate.isBefore(date)) {
            startForMonth(anchor, YearMonth.from(date).plusMonths(1))
        } else {
            candidate
        }
    }

    /** Last start date on or before [date], clamped to the month length. */
    fun lastStartOnOrBefore(anchor: BillingAnchor, date: LocalDate): LocalDate {
        val candidate = startForMonth(anchor, YearMonth.from(date))
        return if (candidate.isAfter(date)) {
            startForMonth(anchor, YearMonth.from(date).minusMonths(1))
        } else {
            candidate
        }
    }

    /** The clamped occurrence of [anchor]'s start day in [month]. */
    fun startForMonth(anchor: BillingAnchor, month: YearMonth): LocalDate =
        clampedDay(month, anchor.startDay)

    /**
     * Builds an anchor that preserves a legacy closing date's statement period.
     *
     * The cycle starts the day after the close, and its length runs from that
     * start through the close inclusive. A close on 20 Nov therefore becomes
     * start day 21 with a 31-day cycle. The derived due date is the cycle end,
     * which intentionally replaces the old separately-stored due date.
     */
    fun anchorFromLegacyClosing(closing: LocalDate): BillingAnchor {
        val startDay = closing.plusDays(1).dayOfMonth
        val thisMonthStart = clampedDay(YearMonth.from(closing), startDay)
        val startDate = if (thisMonthStart.isAfter(closing)) {
            clampedDay(YearMonth.from(closing).minusMonths(1), startDay)
        } else {
            thisMonthStart
        }
        val cycleDays = ChronoUnit.DAYS.between(startDate, closing).toInt() + 1
        return BillingAnchor(
            startDay = startDay,
            cycleDays = cycleDays.coerceIn(MIN_CYCLE_DAYS, MAX_CYCLE_DAYS),
        )
    }

    private fun clampedDay(month: YearMonth, day: Int): LocalDate =
        month.atDay(day.coerceIn(MIN_DAY, month.lengthOfMonth()))
}
