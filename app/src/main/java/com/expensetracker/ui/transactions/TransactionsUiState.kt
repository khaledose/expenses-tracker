package com.expensetracker.ui.transactions

import com.expensetracker.domain.model.DateRange
import com.expensetracker.domain.model.DateRangePreset
import com.expensetracker.domain.model.TransactionFilter
import com.expensetracker.domain.model.TransactionListItem

/** One-shot feedback rendered as a snackbar on the transactions page. */
data class TransactionsNotice(
    val id: Long,
    val message: String,
    val isError: Boolean,
)

/**
 * Everything the transactions page renders. Parsed transaction fields only;
 * raw SMS bodies never enter this state.
 */
data class TransactionsUiState(
    val items: List<TransactionListItem> = emptyList(),
    /** [items] flattened into date headers and preformatted rows. */
    val feed: List<TransactionFeedEntry> = emptyList(),
    val totalCount: Int = 0,
    val loading: Boolean = true,
    val loadingMore: Boolean = false,
    val bankIds: List<String> = emptyList(),
    val filter: TransactionFilter = TransactionFilter.ALL,
    val preset: DateRangePreset = DateRangePreset.ALL_TIME,
    val customRange: DateRange = DateRange(null, null),
    val syncBusy: Boolean = false,
    val savingEdit: Boolean = false,
    val notice: TransactionsNotice? = null,
) {
    /** Total matching rows not yet in [items]. */
    val hasMore: Boolean get() = items.size < totalCount

    val isFiltered: Boolean
        get() = filter.bankId != null || filter.hasDateRange
}
