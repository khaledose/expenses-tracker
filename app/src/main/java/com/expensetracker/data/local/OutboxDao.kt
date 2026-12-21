package com.expensetracker.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.expensetracker.domain.model.OutboxEntityType
import com.expensetracker.domain.model.OutboxState
import java.time.Instant
import kotlinx.coroutines.flow.Flow

@Dao
interface OutboxDao {

    /** Returns the new row id. A duplicate `(entityType, entityId)` aborts. */
    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insert(entity: OutboxEntity): Long

    /** Enqueue-or-ignore; the caller re-queues when the return value is `-1`. */
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertIgnore(entity: OutboxEntity): Long

    @Query(
        "SELECT * FROM outbox WHERE entityType = :entityType AND entityId = :entityId LIMIT 1",
    )
    suspend fun findByEntity(entityType: OutboxEntityType, entityId: String): OutboxEntity?

    @Query("SELECT * FROM outbox WHERE id = :id")
    suspend fun findById(id: Long): OutboxEntity?

    @Query("DELETE FROM outbox WHERE id = :id")
    suspend fun deleteById(id: Long): Int

    @Query("DELETE FROM outbox WHERE entityType = :entityType AND entityId = :entityId")
    suspend fun deleteByEntity(entityType: OutboxEntityType, entityId: String): Int

    /**
     * Durable pending work for one entity type: state PENDING and either never
     * attempted or due. Oldest first so sync preserves creation order.
     */
    @Query(
        """
        SELECT * FROM outbox
        WHERE state = 'PENDING'
          AND entityType = :entityType
          AND (nextAttemptAt IS NULL OR nextAttemptAt <= :now)
        ORDER BY createdAt ASC, id ASC
        LIMIT :limit
        """,
    )
    suspend fun pending(
        now: Instant,
        limit: Int,
        entityType: OutboxEntityType,
    ): List<OutboxEntity>

    @Query(
        """
        UPDATE outbox
        SET state = 'SYNCED', lastError = NULL, nextAttemptAt = NULL
        WHERE entityType = :entityType AND entityId = :entityId
        """,
    )
    suspend fun markSynced(entityType: OutboxEntityType, entityId: String): Int

    @Query(
        """
        UPDATE outbox
        SET state = 'BLOCKED', lastError = :error, nextAttemptAt = NULL
        WHERE entityType = :entityType AND entityId = :entityId
        """,
    )
    suspend fun markBlocked(entityType: OutboxEntityType, entityId: String, error: String?): Int

    @Query(
        """
        UPDATE outbox
        SET state = 'PENDING',
            attemptCount = attemptCount + 1,
            lastError = :error,
            nextAttemptAt = :nextAttemptAt
        WHERE entityType = :entityType AND entityId = :entityId
        """,
    )
    suspend fun markRetry(
        entityType: OutboxEntityType,
        entityId: String,
        error: String?,
        nextAttemptAt: Instant?,
    ): Int

    /** Resets a row to immediately-due PENDING, e.g. after an edit. */
    @Query(
        """
        UPDATE outbox
        SET state = 'PENDING',
            attemptCount = 0,
            lastError = NULL,
            nextAttemptAt = NULL
        WHERE entityType = :entityType AND entityId = :entityId
        """,
    )
    suspend fun requeue(entityType: OutboxEntityType, entityId: String): Int

    @Query(
        """
        SELECT COUNT(*) FROM outbox
        WHERE state = 'PENDING'
          AND (nextAttemptAt IS NULL OR nextAttemptAt <= :now)
        """,
    )
    suspend fun countDuePending(now: Instant): Int

    @Query("SELECT COUNT(*) FROM outbox WHERE state = :state")
    suspend fun countByState(state: OutboxState): Int

    @Query("SELECT COUNT(*) FROM outbox WHERE state = :state")
    fun observeCountByState(state: OutboxState): Flow<Int>

    /** Newest outbox rows in one state, for the sync status list. */
    @Query(
        "SELECT * FROM outbox WHERE state = :state " +
            "ORDER BY createdAt DESC, id DESC LIMIT :limit",
    )
    fun observeByState(state: OutboxState, limit: Int): Flow<List<OutboxEntity>>

    @Query("SELECT COUNT(*) FROM outbox")
    suspend fun count(): Int
}
