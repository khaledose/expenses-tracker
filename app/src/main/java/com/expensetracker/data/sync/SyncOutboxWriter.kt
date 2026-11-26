package com.expensetracker.data.sync

import androidx.room.withTransaction
import com.expensetracker.data.local.ExpensesDatabase
import com.expensetracker.data.local.OutboxDao
import com.expensetracker.data.local.OutboxEntity
import com.expensetracker.data.local.TransactionDao
import com.expensetracker.domain.model.OutboxEntityType
import com.expensetracker.domain.model.OutboxState
import java.time.Instant

/**
 * Enqueue/requeue seam for profile, category, and transaction mutations.
 *
 * T09/T10 call this after an edit or soft delete so:
 * - the tombstone (`deletedAt != null`) is uploaded;
 * - transactions moved by a merge/reassign/delete are uploaded again against
 *   their new parent.
 *
 * Re-queueing resets attempts and backoff so the user's action takes effect on
 * the next run, but it never duplicates a row: `(entityType, entityId)` is
 * unique.
 */
interface SyncOutboxWriter {
    suspend fun enqueueCategory(id: String, now: Instant = Instant.now())

    suspend fun enqueueProfile(id: String, now: Instant = Instant.now())

    suspend fun enqueueTransaction(id: String, now: Instant = Instant.now())

    suspend fun enqueueCategories(ids: Collection<String>, now: Instant = Instant.now()): Int

    suspend fun enqueueProfiles(ids: Collection<String>, now: Instant = Instant.now()): Int

    suspend fun requeueTransactions(ids: Collection<String>, now: Instant = Instant.now()): Int

    /** Re-queues every transaction still assigned to [profileId]. */
    suspend fun requeueTransactionsForProfile(
        profileId: String,
        now: Instant = Instant.now(),
    ): Int

    /** Re-queues every transaction still assigned to [categoryId]. */
    suspend fun requeueTransactionsForCategory(
        categoryId: String,
        now: Instant = Instant.now(),
    ): Int
}

/** Room-backed [SyncOutboxWriter]. */
class DefaultSyncOutboxWriter(
    private val database: ExpensesDatabase,
    private val outboxDao: OutboxDao,
    private val transactionDao: TransactionDao,
) : SyncOutboxWriter {

    override suspend fun enqueueCategory(id: String, now: Instant) =
        enqueue(OutboxEntityType.CATEGORY, id, now)

    override suspend fun enqueueProfile(id: String, now: Instant) =
        enqueue(OutboxEntityType.PROFILE, id, now)

    override suspend fun enqueueTransaction(id: String, now: Instant) =
        enqueue(OutboxEntityType.TRANSACTION, id, now)

    override suspend fun enqueueCategories(ids: Collection<String>, now: Instant) =
        enqueueAll(OutboxEntityType.CATEGORY, ids, now)

    override suspend fun enqueueProfiles(ids: Collection<String>, now: Instant) =
        enqueueAll(OutboxEntityType.PROFILE, ids, now)

    override suspend fun requeueTransactions(ids: Collection<String>, now: Instant) =
        enqueueAll(OutboxEntityType.TRANSACTION, ids, now)

    override suspend fun requeueTransactionsForProfile(
        profileId: String,
        now: Instant,
    ): Int = requeueTransactions(transactionDao.idsForProfile(profileId), now)

    override suspend fun requeueTransactionsForCategory(
        categoryId: String,
        now: Instant,
    ): Int = requeueTransactions(transactionDao.idsForCategory(categoryId), now)

    private suspend fun enqueueAll(
        type: OutboxEntityType,
        ids: Collection<String>,
        now: Instant,
    ): Int = database.withTransaction {
        var changed = 0
        ids.distinct().forEach { id ->
            if (enqueueInTransaction(type, id, now)) changed++
        }
        changed
    }

    private suspend fun enqueue(type: OutboxEntityType, id: String, now: Instant) {
        database.withTransaction { enqueueInTransaction(type, id, now) }
    }

    private suspend fun enqueueInTransaction(
        type: OutboxEntityType,
        id: String,
        now: Instant,
    ): Boolean {
        val inserted = outboxDao.insertIgnore(
            OutboxEntity(
                entityType = type,
                entityId = id,
                state = OutboxState.PENDING,
                createdAt = now,
            ),
        )
        if (inserted != -1L) return true
        return outboxDao.requeue(type, id) > 0
    }
}
