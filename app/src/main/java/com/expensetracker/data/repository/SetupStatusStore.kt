package com.expensetracker.data.repository

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow

/**
 * Aggregate, non-content counts for the setup screen.
 *
 * Deliberately contains no transaction rows, merchant names, amounts, or raw
 * message text: the setup surface must never render transaction content.
 */
data class SetupCounts(
    val transactions: Int = 0,
    val rawSms: Int = 0,
    val pending: Int = 0,
    val synced: Int = 0,
    val blocked: Int = 0,
)

/**
 * Narrow read-only seam implemented by [TransactionRepository] so the setup
 * ViewModel does not depend on Room and can be unit-tested with fakes.
 */
interface SetupStatusStore {
    suspend fun setupCounts(): SetupCounts

    /**
     * Live aggregate counts. The default keeps simple test fakes working; the
     * Room-backed repository overrides it with database-observation flows.
     */
    fun observeCounts(): Flow<SetupCounts> = flow { emit(setupCounts()) }
}
