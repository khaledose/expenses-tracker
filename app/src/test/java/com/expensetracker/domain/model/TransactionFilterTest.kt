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
        assertTrue(TransactionFilter.ALL.matches("CIB", null, null, on25))
        assertTrue(TransactionFilter.ALL.matches("HSBC", "profile-1", "cat-1", on25))
        assertFalse(TransactionFilter.ALL.hasDateRange)
        assertFalse(TransactionFilter.ALL.isActive)
    }

    @Test
    fun bankAndInclusiveDateRangeAreBothRequired() {
        val filter = TransactionFilter(
            bankId = "CIB",
            from = LocalDate.of(2026, 11, 1),
            toInclusive = on25,
        )

        assertTrue(filter.matches("CIB", null, null, LocalDate.of(2026, 11, 1)))
        assertTrue(filter.matches("CIB", null, null, on25))
        assertFalse(filter.matches("CIB", null, null, LocalDate.of(2026, 10, 31)))
        assertFalse(filter.matches("CIB", null, null, LocalDate.of(2026, 11, 26)))
        assertFalse(filter.matches("HSBC", null, null, on25))
        assertTrue(filter.hasDateRange)
        assertTrue(filter.isActive)
    }

    @Test
    fun profileSelectionCoversAllSelectedAndUnassigned() {
        val all = TransactionFilter.ALL
        assertTrue(all.matches("CIB", null, null, on25))
        assertTrue(all.matches("CIB", "profile-1", null, on25))

        val selected = all.withProfile(ProfileFilter.Selected("profile-1"))
        assertTrue(selected.matches("CIB", "profile-1", null, on25))
        assertFalse(selected.matches("CIB", "profile-2", null, on25))
        assertFalse(selected.matches("CIB", null, null, on25))
        assertEquals(ProfileFilter.Selected("profile-1"), selected.profile)

        val unassigned = all.withProfile(ProfileFilter.Unassigned)
        assertTrue(unassigned.matches("CIB", null, null, on25))
        assertFalse(unassigned.matches("CIB", "profile-1", null, on25))
        assertTrue(unassigned.isActive)
    }

    @Test
    fun categorySelectionIsIndependentOfBankAndProfile() {
        val filter = TransactionFilter(
            bankId = "CIB",
            profile = ProfileFilter.Selected("profile-1"),
            categoryId = "cat-dining",
        )

        assertTrue(filter.matches("CIB", "profile-1", "cat-dining", on25))
        assertFalse(filter.matches("CIB", "profile-1", "cat-shopping", on25))
        assertFalse(filter.matches("HSBC", "profile-1", "cat-dining", on25))
        assertFalse(filter.matches("CIB", "profile-2", "cat-dining", on25))
    }

    @Test
    fun switchingProfileDropsTheInvoiceWindow() {
        val filter = TransactionFilter.ALL
            .withProfile(ProfileFilter.Selected("profile-1"))
            .withInvoicePeriod(
                InvoicePeriod(
                    profileId = "profile-1",
                    label = "21 Oct - 20 Nov",
                    from = LocalDate.of(2026, 10, 21),
                    toInclusive = LocalDate.of(2026, 11, 20),
                ),
            )

        assertTrue(filter.matches("CIB", "profile-1", null, LocalDate.of(2026, 11, 10)))
        assertFalse(filter.matches("CIB", "profile-1", null, LocalDate.of(2026, 11, 21)))
        assertEquals(LocalDate.of(2026, 10, 21), filter.effectiveFrom)
        assertEquals(LocalDate.of(2026, 11, 20), filter.effectiveToInclusive)

        val switched = filter.withProfile(ProfileFilter.Selected("profile-2"))
        assertEquals(null, switched.invoicePeriod)
        assertFalse(switched.hasDateRange)
        assertTrue(switched.matches("CIB", "profile-2", null, on25))
    }

    @Test
    fun explicitDateRangeSupersedesTheInvoiceWindow() {
        val filter = TransactionFilter.ALL
            .withInvoicePeriod(
                InvoicePeriod(
                    profileId = "profile-1",
                    label = "21 Oct - 20 Nov",
                    from = LocalDate.of(2026, 10, 21),
                    toInclusive = LocalDate.of(2026, 11, 20),
                ),
            )
            .withDateRange(from = null, toInclusive = null)

        assertEquals(null, filter.invoicePeriod)
        assertFalse(filter.hasDateRange)
    }

    @Test
    fun completingAnInvoiceWindowWithAnotherProfileKeepsBothSelections() {
        val filter = TransactionFilter(
            profile = ProfileFilter.Selected("profile-1"),
            invoicePeriod = InvoicePeriod(
                profileId = "profile-1",
                label = "21 Oct - 20 Nov",
                from = LocalDate.of(2026, 10, 21),
                toInclusive = LocalDate.of(2026, 11, 20),
            ),
        )

        assertTrue(filter.isActive)
        assertTrue(filter.matches("CIB", "profile-1", null, LocalDate.of(2026, 11, 1)))
        assertFalse(filter.matches("CIB", "profile-1", null, LocalDate.of(2026, 11, 21)))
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
