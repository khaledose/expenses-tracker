package com.expensetracker.data.repository

import com.expensetracker.data.local.TransactionDao
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

/**
 * Read-only usage counts for the Categories list. Kept behind a narrow
 * interface so the ViewModel can be tested with a fake and never touches Room.
 */
interface CategoryUsageStore {

    /** Transaction count per category id, refreshed whenever transactions change. */
    fun observeUsageCounts(): Flow<Map<String, Int>>
}

class RoomCategoryUsageStore(
    private val transactionDao: TransactionDao,
) : CategoryUsageStore {

    override fun observeUsageCounts(): Flow<Map<String, Int>> =
        transactionDao.observeCategoryUsage().map { rows ->
            rows.associate { it.categoryId to it.count }
        }
}
