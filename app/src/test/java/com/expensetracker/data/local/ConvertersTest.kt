package com.expensetracker.data.local

import com.expensetracker.domain.model.Category
import com.expensetracker.domain.model.Channel
import com.expensetracker.domain.model.Direction
import com.expensetracker.domain.model.InstrumentType
import com.expensetracker.domain.model.OutboxState
import com.expensetracker.domain.model.ParseStatus
import com.expensetracker.domain.model.ParserMode
import com.expensetracker.domain.model.ParserType
import com.expensetracker.domain.model.StructuredOutputMode
import com.expensetracker.domain.model.TimePrecision
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ConvertersTest {

    private val converters = Converters()

    @Test
    fun instantRoundTrip() {
        val value = Instant.parse("2026-11-23T12:15:00.123Z")
        assertEquals(value, converters.longToInstant(converters.instantToLong(value)))
    }

    @Test
    fun localDateRoundTrip() {
        val value = LocalDate.of(2026, 11, 23)
        assertEquals(value, converters.longToLocalDate(converters.localDateToLong(value)))
    }

    @Test
    fun localTimeRoundTrip() {
        val value = LocalTime.of(15, 26, 42, 1_000_000)
        assertEquals(value, converters.longToLocalTime(converters.localTimeToLong(value)))
    }

    @Test
    fun nullsRoundTripAsNull() {
        assertNull(converters.instantToLong(null))
        assertNull(converters.longToInstant(null))
        assertNull(converters.localDateToLong(null))
        assertNull(converters.longToLocalDate(null))
        assertNull(converters.localTimeToLong(null))
        assertNull(converters.longToLocalTime(null))
        assertNull(converters.directionToString(null))
        assertNull(converters.stringToOutboxState(null))
    }

    @Test
    fun enumsRoundTripThroughNames() {
        Direction.entries.forEach {
            assertEquals(it, converters.stringToDirection(converters.directionToString(it)))
        }
        Category.entries.forEach {
            assertEquals(it, converters.stringToCategory(converters.categoryToString(it)))
        }
        Channel.entries.forEach {
            assertEquals(it, converters.stringToChannel(converters.channelToString(it)))
        }
        InstrumentType.entries.forEach {
            assertEquals(it, converters.stringToInstrumentType(converters.instrumentTypeToString(it)))
        }
        TimePrecision.entries.forEach {
            assertEquals(it, converters.stringToTimePrecision(converters.timePrecisionToString(it)))
        }
        ParseStatus.entries.forEach {
            assertEquals(it, converters.stringToParseStatus(converters.parseStatusToString(it)))
        }
        ParserMode.entries.forEach {
            assertEquals(it, converters.stringToParserMode(converters.parserModeToString(it)))
        }
        OutboxState.entries.forEach {
            assertEquals(it, converters.stringToOutboxState(converters.outboxStateToString(it)))
        }
        ParserType.entries.forEach {
            assertEquals(it, converters.stringToParserType(converters.parserTypeToString(it)))
        }
        StructuredOutputMode.entries.forEach {
            assertEquals(
                it,
                converters.stringToStructuredOutputMode(
                    converters.structuredOutputModeToString(it),
                ),
            )
        }
    }

    @Test
    fun enumNamesArePersistedVerbatim() {
        assertEquals("DEBIT", converters.directionToString(Direction.DEBIT))
        assertEquals("CASH_WITHDRAWAL", converters.categoryToString(Category.CASH_WITHDRAWAL))
        assertEquals("RULES_FALLBACK", converters.parserModeToString(ParserMode.RULES_FALLBACK))
        assertEquals("PENDING", converters.outboxStateToString(OutboxState.PENDING))
    }
}
