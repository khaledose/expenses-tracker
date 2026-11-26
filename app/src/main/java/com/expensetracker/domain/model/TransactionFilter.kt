package com.expensetracker.domain.model

import java.time.LocalDate
import java.time.ZoneId

/**
 * Which profile slice the feed shows. Unassigned (no resolved profile) is a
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
 * The billing module owns the closing/due math and hands the feed concrete,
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
 * What the transactions page is allowed to show. `null` means "no constraint",
 * so the default value is the full feed.
 *
 * Dates are inclusive and interpreted in the bank-local calendar
 * ([BANK_LOCAL_ZONE]) so a transaction shown as 25 Nov is included by a
 * 25 Nov range regardless of the device timezone.
 */
data class TransactionFilter(
    val bankId: String? = null,
    val profile: ProfileFilter = ProfileFilter.All,
    val categoryId: String? = null,
    val from: LocalDate? = null,
    val toInclusive: LocalDate? = null,
    /** Supplied by T14; when set it supersedes [from] / [toInclusive]. */
    val invoicePeriod: InvoicePeriod? = null,
) {
    /** The inclusive range actually applied, invoice window first. */
    val effectiveFrom: LocalDate? get() = invoicePeriod?.from ?: from

    val effectiveToInclusive: LocalDate? get() = invoicePeriod?.toInclusive ?: toInclusive

    val hasDateRange: Boolean
        get() = effectiveFrom != null || effectiveToInclusive != null

    /** True when any filter narrows the feed, for chips and empty-state copy. */
    val isActive: Boolean
        get() = bankId != null ||
            profile != ProfileFilter.All ||
            categoryId != null ||
            hasDateRange

    /**
     * In-memory equivalent of the SQL predicate, shared by fakes and tests.
     * [profileId] is the row's resolved profile, null for Unassigned.
     */
    fun matches(
        bankId: String?,
        profileId: String?,
        categoryId: String?,
        occurredOn: LocalDate,
    ): Boolean {
        val profileMatches = when (val selection = profile) {
            ProfileFilter.All -> true
            ProfileFilter.Unassigned -> profileId == null
            is ProfileFilter.Selected -> profileId == selection.profileId
        }
        val from = effectiveFrom
        val to = effectiveToInclusive
        return (this.bankId == null || (bankId != null && this.bankId == bankId)) &&
            profileMatches &&
            (this.categoryId == null || this.categoryId == categoryId) &&
            (from == null || !occurredOn.isBefore(from)) &&
            (to == null || !occurredOn.isAfter(to))
    }

    fun withBank(bankId: String?): TransactionFilter = copy(bankId = bankId)

    /**
     * A profile change drops any invoice window: a window belongs to one
     * credit profile, and T14 re-applies it after the profile is chosen.
     */
    fun withProfile(profile: ProfileFilter): TransactionFilter =
        copy(profile = profile, invoicePeriod = null)

    fun withCategory(categoryId: String?): TransactionFilter = copy(categoryId = categoryId)

    /** An explicit range supersedes an invoice window applied earlier. */
    fun withDateRange(from: LocalDate?, toInclusive: LocalDate?): TransactionFilter =
        copy(from = from, toInclusive = toInclusive, invoicePeriod = null)

    fun withInvoicePeriod(period: InvoicePeriod): TransactionFilter =
        copy(invoicePeriod = period)

    fun withoutInvoicePeriod(): TransactionFilter = copy(invoicePeriod = null)

    companion object {
        val ALL: TransactionFilter = TransactionFilter()

        /** Bank-local parsing zone shared by the CIB/HSBC bank configuration. */
        val BANK_LOCAL_ZONE: ZoneId = ZoneId.of("Africa/Cairo")
    }
}

/** Quick date-range choices offered above the transaction feed. */
enum class DateRangePreset {
    ALL_TIME,
    THIS_MONTH,
    LAST_30_DAYS,
    THIS_YEAR,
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
