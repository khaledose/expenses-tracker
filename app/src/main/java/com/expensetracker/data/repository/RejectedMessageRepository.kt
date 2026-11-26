package com.expensetracker.data.repository

import com.expensetracker.data.local.RejectedMessageDao
import com.expensetracker.data.local.toEntity
import com.expensetracker.domain.model.RejectedMessage

/**
 * Rejected-message tombstones. Only the hash is stored; [insert] is
 * idempotent by unique `messageHash`.
 */
class RejectedMessageRepository(
    private val rejectedMessageDao: RejectedMessageDao,
) {

    suspend fun exists(messageHash: String): Boolean = rejectedMessageDao.exists(messageHash)

    /** Returns true when the hash was newly recorded, false when it existed. */
    suspend fun insert(message: RejectedMessage): Boolean =
        rejectedMessageDao.insert(message.toEntity()) != -1L

    suspend fun count(): Int = rejectedMessageDao.count()
}
