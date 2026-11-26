package com.expensetracker.data.repository

import com.expensetracker.domain.model.TransactionFilter
import com.expensetracker.domain.model.TransactionListItem
import kotlinx.coroutines.flow.Flow

/**
 * Narrow read-only seam for the transactions page, mirroring
 * [SetupStatusStore]. Keeping Room out of the ViewModel makes the page
 * unit-testable with a fake flow.
 */
interface TransactionFeedStore {

    /**
     * Newest first, filtered by bank and an inclusive bank-local date range.
     * [limit] grows as the user pages; it must be positive.
     */
    fun observeTransactions(
        filter: TransactionFilter,
        limit: Int,
    ): Flow<List<TransactionListItem>>

    /** Number of rows matching [filter], for pagination and the total label. */
    fun observeTransactionCount(filter: TransactionFilter): Flow<Int>

    /** Banks present in local data, newest-independent alphabetical order. */
    fun observeBankIds(): Flow<List<String>>
}
