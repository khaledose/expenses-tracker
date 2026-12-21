package com.expensetracker.ui.settings

import com.expensetracker.domain.model.Direction
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Test

/** Pure formatting used by the Sync status lists and message detail. */
class ProcessingStatusTextTest {

    @Test
    fun directionLabelStatesTheDirectionInWords() {
        assertEquals("Expense", ProcessingStatusText.directionLabel(Direction.DEBIT))
        assertEquals("Income", ProcessingStatusText.directionLabel(Direction.CREDIT))
        assertEquals(
            "Direction unknown",
            ProcessingStatusText.directionLabel(Direction.UNKNOWN),
        )
    }

    @Test
    fun amountUsesMinorUnitsWithoutFloatingPoint() {
        assertEquals("EGP 179.99", ProcessingStatusText.formatAmount(17_999, "EGP"))
        assertEquals("EGP 0.07", ProcessingStatusText.formatAmount(7, "EGP"))
        assertEquals("EGP 1,234.50", ProcessingStatusText.formatAmount(123_450, "EGP"))
    }

    @Test
    fun occurredAndTimestampUseTheBankLocalZone() {
        assertEquals(
            "23 Nov 2026 · 14:15",
            ProcessingStatusText.formatOccurred(
                LocalDate.of(2026, 11, 23),
                LocalTime.of(14, 15),
            ),
        )
        assertEquals(
            "1 Dec, 03:35",
            ProcessingStatusText.formatTimestamp(
                Instant.parse("2026-12-01T01:35:00Z"),
                ZoneId.of("Africa/Cairo"),
            ),
        )
    }
}
