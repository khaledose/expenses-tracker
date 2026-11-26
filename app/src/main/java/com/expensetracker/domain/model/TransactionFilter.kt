package com.expensetracker.domain.model

import java.time.LocalDate
import java.time.ZoneId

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
    val from: LocalDate? = null,
    val toInclusive: LocalDate? = null,
) {
    val hasDateRange: Boolean get() = from != null || toInclusive != null

    /** True when [bankId] and the inclusive date range both match. */
    fun matches(bankId: String?, occurredOn: LocalDate): Boolean =
        (this.bankId == null || (bankId != null && this.bankId == bankId)) &&
            (from == null || !occurredOn.isBefore(from)) &&
            (toInclusive == null || !occurredOn.isAfter(toInclusive))

    fun withBank(bankId: String?): TransactionFilter = copy(bankId = bankId)

    fun withDateRange(from: LocalDate?, toInclusive: LocalDate?): TransactionFilter =
        copy(from = from, toInclusive = toInclusive)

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
