package com.expensetracker.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.expensetracker.domain.model.OutboxState
import java.time.Instant
import kotlinx.coroutines.flow.Flow

@Dao
interface OutboxDao {

    /** Returns the new row id. A duplicate transactionId aborts the transaction. */
    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insert(entity: OutboxEntity): Long

    @Query("SELECT * FROM outbox WHERE transactionId = :transactionId")
    suspend fun findByTransactionId(transactionId: String): OutboxEntity?

    /**
     * Durable pending work: state PENDING and either never attempted or due.
     * Oldest first so sync preserves transaction order as far as possible.
     */
    @Query(
        """
        SELECT * FROM outbox
        WHERE state = 'PENDING'
          AND (nextAttemptAt IS NULL OR nextAttemptAt <= :now)
        ORDER BY createdAt ASC, id ASC
        LIMIT :limit
        """,
    )
    suspend fun pending(now: Instant, limit: Int): List<OutboxEntity>

    @Query(
        """
        UPDATE outbox
        SET state = 'SYNCED', lastError = NULL, nextAttemptAt = NULL
        WHERE transactionId = :transactionId
        """,
    )
    suspend fun markSynced(transactionId: String): Int

    @Query(
        """
        UPDATE outbox
        SET state = 'BLOCKED', lastError = :error, nextAttemptAt = NULL
        WHERE transactionId = :transactionId
        """,
    )
    suspend fun markBlocked(transactionId: String, error: String?): Int

    @Query(
        """
        UPDATE outbox
        SET state = 'PENDING',
            attemptCount = attemptCount + 1,
            lastError = :error,
            nextAttemptAt = :nextAttemptAt
        WHERE transactionId = :transactionId
        """,
    )
    suspend fun markRetry(transactionId: String, error: String?, nextAttemptAt: Instant?): Int

    @Query(
        """
        UPDATE outbox
        SET state = 'PENDING',
            attemptCount = 0,
            lastError = NULL,
            nextAttemptAt = NULL
        WHERE transactionId = :transactionId
        """,
    )
    suspend fun requeueForEdit(transactionId: String): Int

    @Query("SELECT COUNT(*) FROM outbox WHERE state = :state")
    suspend fun countByState(state: OutboxState): Int
    @Query("SELECT COUNT(*) FROM outbox WHERE state = :state")
    fun observeCountByState(state: OutboxState): Flow<Int>

    @Query("SELECT COUNT(*) FROM outbox")
    suspend fun count(): Int
}
