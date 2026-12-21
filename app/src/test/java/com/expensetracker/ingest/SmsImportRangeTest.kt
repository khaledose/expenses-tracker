package com.expensetracker.ingest

import java.time.Clock
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SmsImportRangeTest {

    private val clock = Clock.fixed(
        Instant.parse("2026-11-25T10:00:00Z"),
        ZoneOffset.UTC,
    )

    @Test
    fun thisWeekStartsOnTheLocaleWeekStartAtCairoMidnight() {
        // 25 Nov 2026 is a Wednesday; Cairo is UTC+2 in November.
        assertEquals(
            Instant.parse("2026-11-22T22:00:00Z"),
            SmsImportRange.THIS_WEEK.lowerBound(clock, firstDayOfWeek = DayOfWeek.MONDAY),
        )
        assertEquals(
            Instant.parse("2026-11-21T22:00:00Z"),
            SmsImportRange.THIS_WEEK.lowerBound(clock, firstDayOfWeek = DayOfWeek.SUNDAY),
        )
    }

    @Test
    fun thisWeekOnTheFirstDayOfTheWeekStartsToday() {
        // 23 Nov 2026 is a Monday.
        val mondayMorning = Clock.fixed(Instant.parse("2026-11-23T06:00:00Z"), ZoneOffset.UTC)
        assertEquals(
            Instant.parse("2026-11-22T22:00:00Z"),
            SmsImportRange.THIS_WEEK.lowerBound(
                mondayMorning,
                firstDayOfWeek = DayOfWeek.MONDAY,
            ),
        )
    }

    @Test
    fun thisMonthStartsOnDayOneAtCairoMidnight() {
        assertEquals(
            Instant.parse("2026-10-31T22:00:00Z"),
            SmsImportRange.THIS_MONTH.lowerBound(clock),
        )
        assertEquals(
            SmsImportRange.THIS_MONTH.lowerBound(clock),
            SmsImportRange.DEFAULT.lowerBound(clock),
        )
    }

    @Test
    fun thisYearStartsOnFirstOfJanuaryAtCairoMidnight() {
        assertEquals(
            Instant.parse("2025-12-31T22:00:00Z"),
            SmsImportRange.THIS_YEAR.lowerBound(clock),
        )
    }

    @Test
    fun cairoLocalDateIsUsedAcrossUtcMidnight() {
        // 22:30 UTC is already 00:30 on 25 Nov in Cairo, so the month is still
        // November even though the UTC clock still says 24 Nov.
        val lateNight = Clock.fixed(Instant.parse("2026-11-24T22:30:00Z"), ZoneOffset.UTC)
        assertEquals(
            Instant.parse("2026-10-31T22:00:00Z"),
            SmsImportRange.THIS_MONTH.lowerBound(lateNight),
        )

        // 22:30 UTC on 30 Nov is 00:30 on 1 Dec in Cairo: a new month.
        val cairoDecember = Clock.fixed(Instant.parse("2026-11-30T22:30:00Z"), ZoneOffset.UTC)
        assertEquals(
            Instant.parse("2026-11-30T22:00:00Z"),
            SmsImportRange.THIS_MONTH.lowerBound(cairoDecember),
        )
    }

    @Test
    fun allMessagesHasNoLowerBound() {
        assertNull(SmsImportRange.ALL_MESSAGES.lowerBound(clock))
        assertTrue(SmsImportRange.ALL_MESSAGES.canImport(customFrom = null))
    }

    @Test
    fun customUsesTheChosenDateAtCairoMidnight() {
        // September is Egypt summer time (UTC+3), so midnight is 21:00Z.
        assertEquals(
            Instant.parse("2026-08-31T21:00:00Z"),
            SmsImportRange.CUSTOM.lowerBound(
                clock,
                customDate = LocalDate.of(2026, 9, 1),
            ),
        )
    }

    @Test
    fun customWithoutBothDatesCannotImport() {
        assertNull(SmsImportRange.CUSTOM.lowerBound(clock, customDate = null))
        assertFalse(SmsImportRange.CUSTOM.canImport(customFrom = null, customTo = null))
        assertFalse(
            SmsImportRange.CUSTOM.canImport(
                customFrom = LocalDate.of(2026, 9, 1),
                customTo = null,
            ),
        )
        assertFalse(
            SmsImportRange.CUSTOM.canImport(
                customFrom = null,
                customTo = LocalDate.of(2026, 9, 3),
            ),
        )
        assertTrue(
            SmsImportRange.CUSTOM.canImport(
                customFrom = LocalDate.of(2026, 9, 1),
                customTo = LocalDate.of(2026, 9, 3),
            ),
        )
        SmsImportRange.entries
            .filter { it != SmsImportRange.CUSTOM }
            .forEach { assertTrue(it.canImport(customFrom = null)) }
    }

    @Test
    fun customEndDateIsInclusive() {
        // 1 September in Egypt summer time: midnight is 21:00Z the day before.
        assertEquals(
            Instant.parse("2026-08-31T21:00:00Z"),
            SmsImportRange.CUSTOM.lowerBound(clock, customDate = LocalDate.of(2026, 9, 1)),
        )
        // The upper bound is exclusive, so the whole end day is included.
        assertEquals(
            Instant.parse("2026-09-03T21:00:00Z"),
            SmsImportRange.CUSTOM.upperBoundExclusive(LocalDate.of(2026, 9, 3)),
        )
    }

    @Test
    fun reversedCustomRangeCannotImport() {
        assertFalse(
            SmsImportRange.CUSTOM.canImport(
                customFrom = LocalDate.of(2026, 9, 5),
                customTo = LocalDate.of(2026, 9, 1),
            ),
        )
        // One-day ranges are valid.
        assertTrue(
            SmsImportRange.CUSTOM.canImport(
                customFrom = LocalDate.of(2026, 9, 1),
                customTo = LocalDate.of(2026, 9, 1),
            ),
        )
    }

    @Test
    fun presetsHaveNoUpperBound() {
        assertNull(SmsImportRange.THIS_MONTH.upperBoundExclusive(LocalDate.of(2026, 9, 3)))
        assertNull(SmsImportRange.CUSTOM.upperBoundExclusive(null))
    }

    @Test
    fun everyRangeHasCopyAndTheDefaultIsThisMonth() {
        SmsImportRange.entries.forEach { range ->
            assertTrue(range.label.isNotBlank())
        }
        assertEquals(
            listOf("This week", "This month", "This year", "All messages", "Custom"),
            SmsImportRange.entries.map { it.label },
        )
        assertEquals(SmsImportRange.THIS_MONTH, SmsImportRange.DEFAULT)
        val start = requireNotNull(SmsImportRange.THIS_MONTH.lowerBound(clock))
            .atZone(java.time.ZoneId.of(SmsImportRange.BANK_ZONE))
        assertEquals(1, start.dayOfMonth)
        assertEquals(0, start.hour)
    }
}
