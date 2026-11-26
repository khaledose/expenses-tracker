package com.expensetracker.ingest

import java.time.Clock
import java.time.Instant
import java.time.ZoneId
import java.time.temporal.ChronoUnit

/**
 * Preset inbox import windows. A bounded window keeps a first import small and
 * makes the scoped re-run easy to explain; "All messages" keeps the old
 * behaviour available.
 *
 * Boundaries are bank-local: a day starts at 00:00 Africa/Cairo, matching the
 * timestamp rules used everywhere else in the app.
 */
enum class SmsImportRange(
    val label: String,
    /** Inclusive number of local days, or null for no lower bound. */
    val days: Long?,
) {
    LAST_7_DAYS("Last 7 days", 7),
    LAST_30_DAYS("Last 30 days", 30),
    LAST_90_DAYS("Last 90 days", 90),
    ALL_MESSAGES("All messages", null),
    ;

    /** Inclusive lower bound, or null to scan the whole allowlist. */
    fun from(clock: Clock): Instant? {
        val count = days ?: return null
        val zone = ZoneId.of(BANK_ZONE)
        val startToday = clock.instant().atZone(zone).toLocalDate().atStartOfDay(zone)
        return startToday.minus(count - 1, ChronoUnit.DAYS).toInstant()
    }

    companion object {
        const val BANK_ZONE: String = "Africa/Cairo"
        val DEFAULT: SmsImportRange = LAST_30_DAYS
    }
}
