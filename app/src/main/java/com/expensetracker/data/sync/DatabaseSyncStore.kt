package com.expensetracker.data.sync

import androidx.room.withTransaction
import com.expensetracker.data.local.CategoryDao
import com.expensetracker.data.local.ExpensesDatabase
import com.expensetracker.data.local.OutboxDao
import com.expensetracker.data.local.OutboxEntity
import com.expensetracker.data.local.ProfileDao
import com.expensetracker.data.local.TransactionDao
import com.expensetracker.data.local.toDomain
import com.expensetracker.domain.model.CategoryRecord
import com.expensetracker.domain.model.OutboxEntityType
import com.expensetracker.domain.model.OutboxItem
import com.expensetracker.domain.model.OutboxState
import com.expensetracker.domain.model.Profile
import com.expensetracker.domain.model.Transaction
import java.time.Instant
import java.util.UUID

/**
 * Room-backed [SyncStore]. Kept separate from `TransactionRepository` so the
 * sync engine can read profiles and categories without widening the
 * transaction persistence API.
 *
 * A successful transaction batch also records the server id on the local row;
 * profiles/categories have no server-id column (the server keys them on the
 * stable client id).
 */
class DatabaseSyncStore(
    private val database: ExpensesDatabase,
    private val transactionDao: TransactionDao,
    private val outboxDao: OutboxDao,
    private val profileDao: ProfileDao,
    private val categoryDao: CategoryDao,
) : SyncStore {

    override suspend fun pendingOutbox(
        now: Instant,
        limit: Int,
        entityType: OutboxEntityType,
    ): List<OutboxItem> = outboxDao.pending(now, limit, entityType).map { it.toDomain() }

    override suspend fun outboxFor(
        entityType: OutboxEntityType,
        entityId: String,
    ): OutboxItem? = outboxDao.findByEntity(entityType, entityId)?.toDomain()

    override suspend fun ensureParentRowsExist(now: Instant) {
        database.withTransaction {
            val createdAt = now
            categoryDao.listActive().forEach { category ->
                outboxDao.insertIgnore(
                    OutboxEntity(
                        entityType = OutboxEntityType.CATEGORY,
                        entityId = category.id,
                        state = OutboxState.PENDING,
                        createdAt = createdAt,
                    ),
                )
            }
            profileDao.listActive().forEach { profile ->
                outboxDao.insertIgnore(
                    OutboxEntity(
                        entityType = OutboxEntityType.PROFILE,
                        entityId = profile.id,
                        state = OutboxState.PENDING,
                        createdAt = createdAt,
                    ),
                )
            }
        }
    }

    override suspend fun duePendingCount(now: Instant): Int = outboxDao.countDuePending(now)

    override suspend fun findTransaction(id: UUID): Transaction? =
        transactionDao.findById(id.toString())?.toDomain()

    override suspend fun findProfile(id: String): Profile? =
        profileDao.findById(id)?.toDomain()

    override suspend fun findCategory(id: String): CategoryRecord? =
        categoryDao.findById(id)?.toDomain()

    override suspend fun markSynced(
        item: OutboxItem,
        serverId: String?,
        now: Instant,
    ): Boolean = database.withTransaction {
        if (item.entityType == OutboxEntityType.TRANSACTION && serverId != null) {
            transactionDao.updateServerId(item.entityId, serverId, now)
        }
        outboxDao.markSynced(item.entityType, item.entityId) > 0
    }

    override suspend fun markBlocked(item: OutboxItem, error: String?): Boolean =
        outboxDao.markBlocked(item.entityType, item.entityId, error) > 0

    override suspend fun markRetry(
        item: OutboxItem,
        error: String?,
        nextAttemptAt: Instant?,
    ): Boolean = outboxDao.markRetry(item.entityType, item.entityId, error, nextAttemptAt) > 0
}
