package com.expensetracker.ingest

import java.time.Clock
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.TemporalAdjusters
import java.time.temporal.WeekFields
import java.util.Locale

/**
 * Preset inbox import windows. Presets are a lower bound only: the scan runs
 * from that boundary through now. **Custom** is a closed date range with both
 * an inclusive start and an inclusive end.
 *
 * Boundaries are bank-local. A day starts at 00:00 Africa/Cairo, matching the
 * timestamp rules used everywhere else in the app:
 *
 * - **This week** starts on the first day of the current locale week
 *   (`WeekFields.of(Locale.getDefault()).firstDayOfWeek`), so a Monday-first
 *   device and a Sunday-first device each get their own week.
 * - **This month** starts on day 1.
 * - **This year** starts on 1 January.
 * - **All messages** has no lower bound.
 * - **Custom** uses the chosen start date as the inclusive lower bound and the
 *   chosen end date as the inclusive upper bound.
 */
enum class SmsImportRange(val label: String) {
    THIS_WEEK("This week"),
    THIS_MONTH("This month"),
    THIS_YEAR("This year"),
    ALL_MESSAGES("All messages"),
    CUSTOM("Custom"),
    ;

    /** True when the window needs a user-picked start date before importing. */
    val needsCustomDate: Boolean get() = this == CUSTOM

    /**
     * Inclusive lower bound at 00:00 Africa/Cairo, or null for no lower bound.
     *
     * [CUSTOM] has no bound until [customDate] is chosen. Callers must check
     * [canImport] first; a null bound on Custom must never be read as
     * "import everything".
     */
    fun lowerBound(
        clock: Clock,
        customDate: LocalDate? = null,
        firstDayOfWeek: DayOfWeek = WeekFields.of(Locale.getDefault()).firstDayOfWeek,
    ): Instant? {
        val zone = ZoneId.of(BANK_ZONE)
        val today = clock.instant().atZone(zone).toLocalDate()
        val start = when (this) {
            THIS_WEEK -> today.with(TemporalAdjusters.previousOrSame(firstDayOfWeek))
            THIS_MONTH -> today.withDayOfMonth(1)
            THIS_YEAR -> today.withDayOfYear(1)
            ALL_MESSAGES -> return null
            CUSTOM -> customDate ?: return null
        }
        return start.atStartOfDay(zone).toInstant()
    }

    /**
     * False for [CUSTOM] until both dates are chosen and the end is not before
     * the start. Every preset is always importable.
     */
    fun canImport(customFrom: LocalDate?, customTo: LocalDate? = null): Boolean =
        !needsCustomDate ||
            (
                customFrom != null &&
                    customTo != null &&
                    !customTo.isBefore(customFrom)
                )

    /**
     * Exclusive upper bound for [CUSTOM]: midnight *after* the chosen inclusive
     * end date, so the whole end day is imported. Null for presets and until an
     * end date is chosen.
     */
    fun upperBoundExclusive(customTo: LocalDate? = null): Instant? {
        if (this != CUSTOM) return null
        val end = customTo ?: return null
        return end.plusDays(1).atStartOfDay(ZoneId.of(BANK_ZONE)).toInstant()
    }

    companion object {
        const val BANK_ZONE: String = "Africa/Cairo"
        val DEFAULT: SmsImportRange = THIS_MONTH
    }
}
