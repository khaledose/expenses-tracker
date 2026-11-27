package com.expensetracker.ui.transactions

import com.expensetracker.data.repository.TransactionEditorOptions
import com.expensetracker.data.repository.TransactionFilterOptions
import com.expensetracker.domain.model.DateRange
import com.expensetracker.domain.model.DateRangePreset
import com.expensetracker.domain.model.InvoicePeriod
import com.expensetracker.domain.model.ProfileFilter
import com.expensetracker.domain.model.TransactionFilter
import com.expensetracker.domain.model.TransactionListItem
import com.expensetracker.domain.model.TransactionSort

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
    /** Live filter choices from repositories; never hard-coded. */
    val filterOptions: TransactionFilterOptions = TransactionFilterOptions(),
    /** Live profile/category choices for the editor pickers. */
    val editorOptions: TransactionEditorOptions = TransactionEditorOptions(),
    val filter: TransactionFilter = TransactionFilter.ALL,
    val preset: DateRangePreset = DateRangePreset.ALL_TIME,
    val customRange: DateRange = DateRange(null, null),
    /** Pending review items; drives the Needs Review banner. */
    val pendingReviewCount: Int = 0,
    /**
     * T14 hook. The billing module populates invoice windows once a credit
     * profile has a valid cycle; until then the sheet shows [invoiceFilterHint].
     */
    val availableInvoicePeriods: List<InvoicePeriod> = emptyList(),
    /** Why invoice chips are absent: all profiles, non-credit, or setup needed. */
    val invoiceFilterHint: InvoiceFilterHint? = null,
    val syncBusy: Boolean = false,
    val savingEdit: Boolean = false,
    val savingCreate: Boolean = false,
    /** Increments once a manual row is durably stored; closes the create form. */
    val createCompletedSignal: Long = 0L,
    val notice: TransactionsNotice? = null,
) {
    /** Total matching rows not yet in [items]. */
    val hasMore: Boolean get() = items.size < totalCount

    /**
     * The normal first view: this month, newest first, no other narrowing.
     * It is a period default, not a user-applied filter, so it must not show an
     * active-filter badge or a removable chip, and an empty feed should read
     * "No transactions this month" rather than "No matches".
     */
    val isDefaultMonthView: Boolean
        get() = preset == DateRangePreset.THIS_MONTH &&
            filter.invoicePeriod == null &&
            filter.profile == ProfileFilter.All &&
            filter.categoryId == null &&
            filter.merchantId == null &&
            !filter.hasAmountRange &&
            filter.syncState == null

    /** True only when the user narrowed the feed beyond the month default. */
    val isFiltered: Boolean get() = filter.isActive && !isDefaultMonthView

    /** Current feed order; sorting lives on the filter so pagination agrees. */
    val sort: TransactionSort get() = filter.sort

    val showReviewBanner: Boolean get() = pendingReviewCount > 0
}
