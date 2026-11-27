package com.expensetracker.domain.model

import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TransactionFilterTest {

    private val on25 = LocalDate.of(2026, 11, 25)

    /** Convenience: a matching row with no optional filters set. */
    private fun TransactionFilter.matchesRow(
        profileId: String? = null,
        categoryId: String? = null,
        merchantId: String? = null,
        amountMinor: Long = 8721,
        currency: String = "EGP",
        syncState: OutboxState? = null,
        occurredOn: LocalDate = on25,
    ): Boolean = matches(
        profileId = profileId,
        categoryId = categoryId,
        merchantId = merchantId,
        amountMinor = amountMinor,
        currency = currency,
        syncState = syncState,
        occurredOn = occurredOn,
    )

    @Test
    fun emptyFilterMatchesEverythingAndIsInactive() {
        assertTrue(TransactionFilter.ALL.matchesRow())
        assertTrue(TransactionFilter.ALL.matchesRow(profileId = "profile-1", categoryId = "cat-1"))
        assertFalse(TransactionFilter.ALL.hasDateRange)
        assertFalse(TransactionFilter.ALL.hasAmountRange)
        assertFalse(TransactionFilter.ALL.isActive)
        assertEquals(TransactionSort.NEWEST, TransactionFilter.ALL.sort)
    }

    @Test
    fun inclusiveDateRangeIsRequiredAtBothBoundaries() {
        val filter = TransactionFilter(
            from = LocalDate.of(2026, 11, 1),
            toInclusive = on25,
        )

        assertTrue(filter.matchesRow(occurredOn = LocalDate.of(2026, 11, 1)))
        assertTrue(filter.matchesRow(occurredOn = on25))
        assertFalse(filter.matchesRow(occurredOn = LocalDate.of(2026, 10, 31)))
        assertFalse(filter.matchesRow(occurredOn = LocalDate.of(2026, 11, 26)))
        assertTrue(filter.hasDateRange)
        assertTrue(filter.isActive)
    }

    @Test
    fun profileSelectionCoversAllSelectedAndUnassigned() {
        val all = TransactionFilter.ALL
        assertTrue(all.matchesRow())
        assertTrue(all.matchesRow(profileId = "profile-1"))

        val selected = all.withProfile(ProfileFilter.Selected("profile-1"))
        assertTrue(selected.matchesRow(profileId = "profile-1"))
        assertFalse(selected.matchesRow(profileId = "profile-2"))
        assertFalse(selected.matchesRow(profileId = null))
        assertEquals(ProfileFilter.Selected("profile-1"), selected.profile)

        val unassigned = all.withProfile(ProfileFilter.Unassigned)
        assertTrue(unassigned.matchesRow(profileId = null))
        assertFalse(unassigned.matchesRow(profileId = "profile-1"))
        assertTrue(unassigned.isActive)
    }

    @Test
    fun categoryMerchantAndSyncStateAreIndependent() {
        val filter = TransactionFilter(
            profile = ProfileFilter.Selected("profile-1"),
            categoryId = "cat-dining",
            merchantId = "merchant-1",
            syncState = OutboxState.PENDING,
        )

        assertTrue(
            filter.matchesRow(
                profileId = "profile-1",
                categoryId = "cat-dining",
                merchantId = "merchant-1",
                syncState = OutboxState.PENDING,
            ),
        )
        assertFalse(
            filter.matchesRow(
                profileId = "profile-1",
                categoryId = "cat-shopping",
                merchantId = "merchant-1",
                syncState = OutboxState.PENDING,
            ),
        )
        assertFalse(
            filter.matchesRow(
                profileId = "profile-1",
                categoryId = "cat-dining",
                merchantId = "merchant-2",
                syncState = OutboxState.PENDING,
            ),
        )
        assertFalse(
            filter.matchesRow(
                profileId = "profile-1",
                categoryId = "cat-dining",
                merchantId = "merchant-1",
                syncState = OutboxState.SYNCED,
            ),
        )
        assertTrue(filter.isActive)
    }

    @Test
    fun amountRangeIsInclusiveAndOnlyMatchesEgp() {
        val filter = TransactionFilter(minAmountMinor = 1_000, maxAmountMinor = 5_000)

        assertTrue(filter.matchesRow(amountMinor = 1_000))
        assertTrue(filter.matchesRow(amountMinor = 5_000))
        assertFalse(filter.matchesRow(amountMinor = 999))
        assertFalse(filter.matchesRow(amountMinor = 5_001))
        // The SQL predicate constrains EGP; the in-memory mirror must too.
        assertFalse(filter.matchesRow(amountMinor = 2_000, currency = "USD"))
        assertTrue(filter.hasAmountRange)
        assertTrue(filter.isActive)
    }

    @Test
    fun openEndedAmountRangeKeepsTheOtherBound() {
        val atLeast = TransactionFilter(minAmountMinor = 2_000)
        assertTrue(atLeast.matchesRow(amountMinor = 2_000))
        assertFalse(atLeast.matchesRow(amountMinor = 1_999))

        val atMost = TransactionFilter(maxAmountMinor = 2_000)
        assertTrue(atMost.matchesRow(amountMinor = 2_000))
        assertFalse(atMost.matchesRow(amountMinor = 2_001))
    }

    @Test
    fun clearingTheAmountRangeRemovesTheConstraint() {
        val filter = TransactionFilter.ALL.withAmountRange(1_000, 5_000)
        assertTrue(filter.hasAmountRange)

        val cleared = filter.withAmountRange(null, null)
        assertFalse(cleared.hasAmountRange)
        assertTrue(cleared.matchesRow(amountMinor = 100, currency = "USD"))
    }

    @Test
    fun sortingDoesNotMakeTheFilterActive() {
        val sorted = TransactionFilter.ALL.withSort(TransactionSort.MERCHANT_ASC)

        assertFalse(sorted.isActive)
        assertEquals(TransactionSort.MERCHANT_ASC, sorted.sort)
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

        assertTrue(filter.matchesRow(profileId = "profile-1", occurredOn = LocalDate.of(2026, 11, 10)))
        assertFalse(filter.matchesRow(profileId = "profile-1", occurredOn = LocalDate.of(2026, 11, 21)))
        assertEquals(LocalDate.of(2026, 10, 21), filter.effectiveFrom)
        assertEquals(LocalDate.of(2026, 11, 20), filter.effectiveToInclusive)

        val switched = filter.withProfile(ProfileFilter.Selected("profile-2"))
        assertEquals(null, switched.invoicePeriod)
        assertFalse(switched.hasDateRange)
        assertTrue(switched.matchesRow(profileId = "profile-2"))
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
        assertTrue(filter.matchesRow(profileId = "profile-1", occurredOn = LocalDate.of(2026, 11, 1)))
        assertFalse(filter.matchesRow(profileId = "profile-1", occurredOn = LocalDate.of(2026, 11, 21)))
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
    fun lastThreeMonthsIsARollingInclusiveWindow() {
        val range = TransactionDateRanges.resolve(
            preset = DateRangePreset.LAST_3_MONTHS,
            today = on25,
        )

        assertEquals(LocalDate.of(2026, 8, 26), range.from)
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
