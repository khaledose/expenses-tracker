package com.expensetracker.domain.model

import java.time.LocalDate
import java.time.ZoneId

/**
 * Which wallet slice the feed shows. Unassigned (no resolved profile) is a
 * first-class choice, not an empty state, because SMS rows can land there when
 * auto-create is off or a profile is deleted.
 */
sealed interface ProfileFilter {
    data object All : ProfileFilter

    data object Unassigned : ProfileFilter

    data class Selected(val profileId: String) : ProfileFilter
}

/**
 * T14 hook: one credit-card invoice window.
 *
 * The billing module owns the cycle math and hands the feed concrete,
 * inclusive bank-local dates plus a display label. The feed never derives a
 * statement period itself; it only narrows [TransactionFilter] with the dates
 * it is given.
 */
data class InvoicePeriod(
    val profileId: String,
    val label: String,
    val from: LocalDate,
    val toInclusive: LocalDate,
    /** Payment due date for this statement, when the billing module knows it. */
    val dueDate: LocalDate? = null,
)

/**
 * Feed order. Sorting lives on [TransactionFilter] so the SQL query and the
 * growing-LIMIT pagination always agree; it is not a narrowing filter and does
 * not affect [TransactionFilter.isActive].
 */
enum class TransactionSort {
    NEWEST,
    OLDEST,
    AMOUNT_DESC,
    AMOUNT_ASC,
    MERCHANT_ASC,
}

/**
 * What the transactions page is allowed to show. `null` means "no constraint",
 * so the default value is the full feed.
 *
 * Dates are inclusive and interpreted in the bank-local calendar
 * ([BANK_LOCAL_ZONE]) so a transaction shown as 25 Nov is included by a
 * 25 Nov range regardless of the device timezone.
 *
 * An amount range only ever matches EGP rows, mirroring the SQL predicate:
 * mixing currencies into one numeric range would compare unlike minor units.
 */
data class TransactionFilter(
    val profile: ProfileFilter = ProfileFilter.All,
    val categoryId: String? = null,
    val merchantId: String? = null,
    val from: LocalDate? = null,
    val toInclusive: LocalDate? = null,
    /** Supplied by T14; when set it supersedes [from] / [toInclusive]. */
    val invoicePeriod: InvoicePeriod? = null,
    val minAmountMinor: Long? = null,
    val maxAmountMinor: Long? = null,
    val syncState: OutboxState? = null,
    val sort: TransactionSort = TransactionSort.NEWEST,
) {
    /** The inclusive range actually applied, invoice window first. */
    val effectiveFrom: LocalDate? get() = invoicePeriod?.from ?: from

    val effectiveToInclusive: LocalDate? get() = invoicePeriod?.toInclusive ?: toInclusive

    val hasDateRange: Boolean
        get() = effectiveFrom != null || effectiveToInclusive != null

    /** True when an amount range is set; only EGP rows can match it. */
    val hasAmountRange: Boolean
        get() = minAmountMinor != null || maxAmountMinor != null

    /** True when any filter narrows the feed, for chips and empty-state copy. */
    val isActive: Boolean
        get() = profile != ProfileFilter.All ||
            categoryId != null ||
            merchantId != null ||
            hasDateRange ||
            hasAmountRange ||
            syncState != null

    /**
     * In-memory equivalent of the SQL predicate, shared by fakes and tests.
     * [profileId] is the row's resolved profile, null for Unassigned.
     */
    fun matches(
        profileId: String?,
        categoryId: String?,
        merchantId: String?,
        amountMinor: Long,
        currency: String,
        syncState: OutboxState?,
        occurredOn: LocalDate,
    ): Boolean {
        val profileMatches = when (val selection = profile) {
            ProfileFilter.All -> true
            ProfileFilter.Unassigned -> profileId == null
            is ProfileFilter.Selected -> profileId == selection.profileId
        }
        val from = effectiveFrom
        val to = effectiveToInclusive
        val amountMatches = if (!hasAmountRange) {
            true
        } else {
            currency == "EGP" &&
                (minAmountMinor == null || amountMinor >= minAmountMinor) &&
                (maxAmountMinor == null || amountMinor <= maxAmountMinor)
        }
        return profileMatches &&
            (this.categoryId == null || this.categoryId == categoryId) &&
            (this.merchantId == null || this.merchantId == merchantId) &&
            amountMatches &&
            (this.syncState == null || this.syncState == syncState) &&
            (from == null || !occurredOn.isBefore(from)) &&
            (to == null || !occurredOn.isAfter(to))
    }

    /**
     * A profile change drops any invoice window: a window belongs to one
     * credit profile, and the invoice resolver re-applies it after the profile
     * is chosen.
     */
    fun withProfile(profile: ProfileFilter): TransactionFilter =
        copy(profile = profile, invoicePeriod = null)

    fun withCategory(categoryId: String?): TransactionFilter = copy(categoryId = categoryId)

    fun withMerchant(merchantId: String?): TransactionFilter = copy(merchantId = merchantId)

    /** An explicit range supersedes an invoice window applied earlier. */
    fun withDateRange(from: LocalDate?, toInclusive: LocalDate?): TransactionFilter =
        copy(from = from, toInclusive = toInclusive, invoicePeriod = null)

    fun withInvoicePeriod(period: InvoicePeriod): TransactionFilter =
        copy(invoicePeriod = period)

    fun withoutInvoicePeriod(): TransactionFilter = copy(invoicePeriod = null)

    /** Both bounds null clears the amount range. */
    fun withAmountRange(minMinor: Long?, maxMinor: Long?): TransactionFilter =
        copy(minAmountMinor = minMinor, maxAmountMinor = maxMinor)

    fun withSyncState(syncState: OutboxState?): TransactionFilter =
        copy(syncState = syncState)

    fun withSort(sort: TransactionSort): TransactionFilter = copy(sort = sort)

    companion object {
        val ALL: TransactionFilter = TransactionFilter()

        /** Bank-local parsing zone shared by the CIB/HSBC bank configuration. */
        val BANK_LOCAL_ZONE: ZoneId = ZoneId.of("Africa/Cairo")
    }
}

/** Quick date-range choices offered above the transaction feed. */
enum class DateRangePreset {
    THIS_MONTH,
    LAST_30_DAYS,
    LAST_3_MONTHS,
    THIS_YEAR,
    ALL_TIME,
    CUSTOM,
}

/** An inclusive, bank-local date range. */
data class DateRange(
    val from: LocalDate?,
    val toInclusive: LocalDate?,
)

/**
 * Resolves a preset against [today]. Presets are pure so the filter chips can
 * be unit-tested without a clock or a ViewModel.
 */
object TransactionDateRanges {

    fun resolve(
        preset: DateRangePreset,
        today: LocalDate,
        custom: DateRange = DateRange(null, null),
    ): DateRange = when (preset) {
        DateRangePreset.ALL_TIME -> DateRange(null, null)
        DateRangePreset.THIS_MONTH -> DateRange(
            from = today.withDayOfMonth(1),
            toInclusive = today,
        )

        DateRangePreset.LAST_30_DAYS -> DateRange(
            from = today.minusDays(29),
            toInclusive = today,
        )

        // Rolling three calendar months, inclusive of today and of the same
        // day three months back.
        DateRangePreset.LAST_3_MONTHS -> DateRange(
            from = today.minusMonths(3).plusDays(1),
            toInclusive = today,
        )

        DateRangePreset.THIS_YEAR -> DateRange(
            from = today.withDayOfYear(1),
            toInclusive = today,
        )

        DateRangePreset.CUSTOM -> normalize(custom.from, custom.toInclusive)
    }

    /** Swaps a reversed custom range so the query never returns nothing by accident. */
    fun normalize(from: LocalDate?, toInclusive: LocalDate?): DateRange {
        if (from != null && toInclusive != null && from.isAfter(toInclusive)) {
            return DateRange(from = toInclusive, toInclusive = from)
        }
        return DateRange(from = from, toInclusive = toInclusive)
    }
}
