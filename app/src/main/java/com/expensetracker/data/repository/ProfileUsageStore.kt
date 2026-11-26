package com.expensetracker.data.repository

import com.expensetracker.data.local.TransactionDao
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

/**
 * Narrow read seam for per-wallet transaction counts. The Profiles ViewModel
 * consumes this instead of touching Room, so the list and the counts can be
 * combined from two independent flows.
 *
 * A wallet with no transactions is absent from [observeUsage]; callers should
 * treat a missing id as zero. Unassigned rows are never counted here.
 */
interface ProfileUsageStore {
    fun observeUsage(): Flow<Map<String, Int>>
}

@Singleton
class RoomProfileUsageStore @Inject constructor(
    private val transactionDao: TransactionDao,
) : ProfileUsageStore {

    override fun observeUsage(): Flow<Map<String, Int>> =
        transactionDao.observeProfileUsage().map { rows ->
            rows.associate { row -> row.profileId to row.count }
        }
}
