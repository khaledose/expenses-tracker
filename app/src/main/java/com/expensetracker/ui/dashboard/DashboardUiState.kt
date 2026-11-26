package com.expensetracker.ui.dashboard

import com.expensetracker.domain.dashboard.DashboardBudgetSummary
import com.expensetracker.domain.dashboard.DashboardCategoryShare
import com.expensetracker.domain.dashboard.DashboardDataBounds
import com.expensetracker.domain.dashboard.DashboardDateRange
import com.expensetracker.domain.dashboard.DashboardRangePreset
import com.expensetracker.domain.dashboard.DashboardTotals
import com.expensetracker.domain.dashboard.DashboardTrend
import com.expensetracker.domain.model.Profile
import com.expensetracker.domain.model.ProfileFilter
import java.time.LocalDate
import java.util.Locale

/**
 * Everything the filter sheet mutates. Keeping it in one value makes reset
 * ("clear filters") a single assignment and makes the active badge a pure
 * derivation.
 */
data class DashboardFilter(
    val rangePreset: DashboardRangePreset = DashboardRangePreset.THIS_MONTH,
    val customRange: DashboardDateRange = DashboardDateRange.ALL_TIME,
    val profile: ProfileFilter = ProfileFilter.All,
    val currency: String = DEFAULT_CURRENCY,
) {
    /** A filter is active when it differs from This month + All + the default currency. */
    fun isActive(defaultCurrency: String): Boolean =
        rangePreset != DashboardRangePreset.THIS_MONTH ||
            profile != ProfileFilter.All ||
            !currency.equals(defaultCurrency, ignoreCase = true)

    companion object {
        const val DEFAULT_CURRENCY: String = "EGP"

        /** EGP when present, otherwise the first currency with rows, else EGP. */
        fun defaultCurrency(available: List<String>): String {
            if (available.any { it.equals(DEFAULT_CURRENCY, ignoreCase = true) }) {
                return DEFAULT_CURRENCY
            }
            return available.firstOrNull() ?: DEFAULT_CURRENCY
        }

        fun normalizeCurrency(value: String): String = value.trim().uppercase(Locale.ROOT)
    }
}

/**
 * Whole-screen dashboard state.
 *
 * [range] is the effective range actually queried: for All time (or a
 * one-sided custom range) it is filled from [dataBounds] so T06 can label the
 * period in full dates. [loading] is only the initial/refresh flag; a
 * successful empty result is [isEmpty], not an error.
 */
data class DashboardUiState(
    val loading: Boolean = true,
    val error: String? = null,
    val filter: DashboardFilter = DashboardFilter(),
    val range: DashboardDateRange = DashboardDateRange.ALL_TIME,
    val today: LocalDate? = null,
    val profiles: List<Profile> = emptyList(),
    val availableCurrencies: List<String> = emptyList(),
    val totals: DashboardTotals = DashboardTotals.EMPTY,
    val categories: List<DashboardCategoryShare> = emptyList(),
    val topCategories: List<DashboardCategoryShare> = emptyList(),
    val trend: DashboardTrend = DashboardTrend.EMPTY,
    val budgetSummary: DashboardBudgetSummary = DashboardBudgetSummary.EMPTY,
    val dataBounds: DashboardDataBounds = DashboardDataBounds.EMPTY,
) {
    /** The currency a fresh filter would choose for the current currency list. */
    val defaultCurrency: String get() = DashboardFilter.defaultCurrency(availableCurrencies)

    val hasActiveFilters: Boolean get() = filter.isActive(defaultCurrency)

    /** True when the period has no D8 debit rows; credits do not make it non-empty. */
    val isEmpty: Boolean
        get() = !loading && error == null && totals.debitCount == 0

    /** True when any D8 spend row exists for this currency/profile, even outside the period. */
    val hasAnyData: Boolean
        get() = !loading && error == null && !dataBounds.isEmpty

    val hasSpend: Boolean get() = totals.debitMinor > 0L

    companion object {
        const val LOAD_ERROR: String = "Could not read the dashboard."
        const val EMPTY_TITLE: String = "No spending in this period"
        const val SHOW_ALL_TIME: String = "Show all time"
        const val D8_NOTE: String =
            "Debits only · transfers and cash withdrawals are excluded"
    }
}
