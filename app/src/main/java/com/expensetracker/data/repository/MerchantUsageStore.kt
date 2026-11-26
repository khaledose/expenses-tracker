package com.expensetracker.data.repository

import com.expensetracker.data.local.TransactionDao
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

/**
 * Read-only usage counts for the Merchants list. Kept behind a narrow interface
 * so the ViewModel can be tested with a fake and never loads transaction rows
 * or SMS bodies.
 */
interface MerchantUsageStore {

    /** Transaction count per merchant id, refreshed whenever transactions change. */
    fun observeUsageCounts(): Flow<Map<String, Int>>
}

class RoomMerchantUsageStore(
    private val transactionDao: TransactionDao,
) : MerchantUsageStore {

    override fun observeUsageCounts(): Flow<Map<String, Int>> =
        transactionDao.observeMerchantUsage().map { rows ->
            rows.associate { it.merchantId to it.count }
        }
}
