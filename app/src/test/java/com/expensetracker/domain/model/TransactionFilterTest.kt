package com.expensetracker.domain.model

import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TransactionFilterTest {

    private val on25 = LocalDate.of(2026, 11, 25)

    @Test
    fun emptyFilterMatchesEverything() {
        assertTrue(TransactionFilter.ALL.matches("CIB", on25))
        assertTrue(TransactionFilter.ALL.matches("HSBC", on25))
        assertFalse(TransactionFilter.ALL.hasDateRange)
    }

    @Test
    fun bankAndInclusiveDateRangeAreBothRequired() {
        val filter = TransactionFilter(
            bankId = "CIB",
            from = LocalDate.of(2026, 11, 1),
            toInclusive = on25,
        )

        assertTrue(filter.matches("CIB", LocalDate.of(2026, 11, 1)))
        assertTrue(filter.matches("CIB", on25))
        assertFalse(filter.matches("CIB", LocalDate.of(2026, 10, 31)))
        assertFalse(filter.matches("CIB", LocalDate.of(2026, 11, 26)))
        assertFalse(filter.matches("HSBC", on25))
        assertTrue(filter.hasDateRange)
    }

    @Test
    fun thisMonthStartsOnTheFirstAndEndsToday() {
        val range = TransactionDateRanges.resolve(
            preset = DateRangePreset.THIS_MONTH,
            today = on25,
        )

        assertEquals(LocalDate.of(2026, 11, 1), range.from)
        assertEquals(on25, range.toInclusive)
    }

    @Test
    fun lastThirtyDaysIncludesToday() {
        val range = TransactionDateRanges.resolve(
            preset = DateRangePreset.LAST_30_DAYS,
            today = on25,
        )

        assertEquals(LocalDate.of(2026, 10, 27), range.from)
        assertEquals(on25, range.toInclusive)
    }

    @Test
    fun thisYearStartsOnJanuaryFirst() {
        val range = TransactionDateRanges.resolve(
            preset = DateRangePreset.THIS_YEAR,
            today = on25,
        )

        assertEquals(LocalDate.of(2026, 1, 1), range.from)
        assertEquals(on25, range.toInclusive)
    }

    @Test
    fun customRangeIsSwappedWhenReversed() {
        val range = TransactionDateRanges.normalize(
            from = on25,
            toInclusive = LocalDate.of(2026, 11, 1),
        )

        assertEquals(LocalDate.of(2026, 11, 1), range.from)
        assertEquals(on25, range.toInclusive)
    }

    @Test
    fun allTimeHasNoBounds() {
        val range = TransactionDateRanges.resolve(
            preset = DateRangePreset.ALL_TIME,
            today = on25,
        )

        assertEquals(null, range.from)
        assertEquals(null, range.toInclusive)
    }
}
