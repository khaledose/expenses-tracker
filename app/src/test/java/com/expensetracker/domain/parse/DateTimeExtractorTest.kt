package com.expensetracker.domain.parse

import com.expensetracker.domain.model.TimePrecision
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime
import org.junit.Assert.assertEquals
import org.junit.Test

class DateTimeExtractorTest {

    private val cairo: ZoneId = ZoneId.of("Africa/Cairo")

    @Test
    fun dateAndTimeAreCombinedInTheBankTimezone() {
        val receivedAt = Instant.parse("2026-11-25T09:05:00Z")
        val parsed = DateTimeExtractor.extract(
            body = "on 25/11/26 at 11:02",
            datePattern = DateTimeExtractor.SLASH_DATE,
            zone = cairo,
            receivedAt = receivedAt,
        )

        assertEquals(LocalDate.of(2026, 11, 25), parsed.occurredOn)
        assertEquals(LocalTime.of(11, 2), parsed.occurredTime)
        assertEquals(TimePrecision.EXACT, parsed.timePrecision)
        assertEquals(
            ZonedDateTime.of(LocalDate.of(2026, 11, 25), LocalTime.of(11, 2), cairo).toInstant(),
            parsed.occurredAt,
        )
    }

    @Test
    fun dateOnlyUsesTheReceivedTimeOfDay() {
        val receivedAt = Instant.parse("2026-11-23T12:15:00Z") // 14:15 Cairo
        val parsed = DateTimeExtractor.extract(
            body = "on 23/11/2026 at APPLE.COM/BILL",
            datePattern = DateTimeExtractor.SLASH_DATE,
            zone = cairo,
            receivedAt = receivedAt,
        )

        assertEquals(LocalDate.of(2026, 11, 23), parsed.occurredOn)
        assertEquals(LocalTime.of(14, 15), parsed.occurredTime)
        assertEquals(TimePrecision.RECEIVED_TIME, parsed.timePrecision)
        assertEquals(
            ZonedDateTime.of(LocalDate.of(2026, 11, 23), LocalTime.of(14, 15), cairo).toInstant(),
            parsed.occurredAt,
        )
    }

    @Test
    fun noUsableDateFallsBackToTheReceivedTimestamp() {
        val receivedAt = Instant.parse("2026-11-19T13:30:00Z") // 15:30 Cairo
        val parsed = DateTimeExtractor.extract(
            body = "no date in this message",
            datePattern = DateTimeExtractor.SLASH_DATE,
            zone = cairo,
            receivedAt = receivedAt,
        )

        assertEquals(receivedAt, parsed.occurredAt)
        assertEquals(LocalDate.of(2026, 11, 19), parsed.occurredOn)
        assertEquals(LocalTime.of(15, 30), parsed.occurredTime)
        assertEquals(TimePrecision.RECEIVED_TIMESTAMP, parsed.timePrecision)
    }

    @Test
    fun invalidCalendarDateFallsBackToTheReceivedTimestamp() {
        val receivedAt = Instant.parse("2026-11-19T13:30:00Z")
        val parsed = DateTimeExtractor.extract(
            body = "on 31/02/26 at 10:00",
            datePattern = DateTimeExtractor.SLASH_DATE,
            zone = cairo,
            receivedAt = receivedAt,
        )

        assertEquals(receivedAt, parsed.occurredAt)
        assertEquals(TimePrecision.RECEIVED_TIMESTAMP, parsed.timePrecision)
    }

    @Test
    fun twoDigitYearRollsBackWhenItWouldBeMoreThanOneDayInTheFuture() {
        val received = LocalDate.of(2027, 2, 1)
        assertEquals(
            LocalDate.of(1999, 1, 1),
            DateTimeExtractor.resolveDate(1, 1, 99, received),
        )
        assertEquals(
            LocalDate.of(2026, 12, 31),
            DateTimeExtractor.resolveDate(31, 12, 26, received),
        )
    }

    @Test
    fun dashDatesAreParsedForInstaPay() {
        val receivedAt = Instant.parse("2026-11-19T13:30:00Z")
        val parsed = DateTimeExtractor.extract(
            body = "بتاريخ 19-11-2026 15:26",
            datePattern = DateTimeExtractor.DASH_DATE,
            zone = cairo,
            receivedAt = receivedAt,
        )

        assertEquals(LocalDate.of(2026, 11, 19), parsed.occurredOn)
        assertEquals(LocalTime.of(15, 26), parsed.occurredTime)
        assertEquals(TimePrecision.EXACT, parsed.timePrecision)
    }
}
