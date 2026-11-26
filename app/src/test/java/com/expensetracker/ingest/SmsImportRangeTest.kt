package com.expensetracker.ingest

import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SmsImportRangeTest {

    private val clock = Clock.fixed(
        Instant.parse("2026-11-25T10:00:00Z"),
        ZoneOffset.UTC,
    )

    @Test
    fun sevenDaysStartsAtCairoMidnightSixDaysBack() {
        // 12:00 in Cairo on 25 Nov; the window includes today plus six days.
        assertEquals(
            Instant.parse("2026-11-18T22:00:00Z"),
            SmsImportRange.LAST_7_DAYS.from(clock),
        )
    }

    @Test
    fun thirtyAndNinetyDaysUseTheSameBoundaryRule() {
        // Late October is still Egypt summer time (UTC+3), so midnight is 21:00Z.
        assertEquals(
            Instant.parse("2026-10-26T21:00:00Z"),
            SmsImportRange.LAST_30_DAYS.from(clock),
        )
        assertEquals(
            Instant.parse("2026-08-27T21:00:00Z"),
            SmsImportRange.LAST_90_DAYS.from(clock),
        )
    }

    @Test
    fun cairoLocalDateIsUsedAcrossUtcMidnight() {
        // 22:30 UTC is already 00:30 on 25 Nov in Cairo.
        val lateNight = Clock.fixed(Instant.parse("2026-11-24T22:30:00Z"), ZoneOffset.UTC)
        assertEquals(
            Instant.parse("2026-11-18T22:00:00Z"),
            SmsImportRange.LAST_7_DAYS.from(lateNight),
        )
    }

    @Test
    fun allMessagesHasNoLowerBound() {
        assertNull(SmsImportRange.ALL_MESSAGES.from(clock))
        assertNull(SmsImportRange.ALL_MESSAGES.days)
    }

    @Test
    fun everyRangeHasCopyAndTheDefaultIsBounded() {
        SmsImportRange.entries.forEach { range ->
            assertEquals(true, range.label.isNotBlank())
        }
        assertEquals(SmsImportRange.LAST_30_DAYS, SmsImportRange.DEFAULT)
    }
}
