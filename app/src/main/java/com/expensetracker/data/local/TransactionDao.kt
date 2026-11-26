package com.expensetracker.data.local

import androidx.room.Dao
import androidx.room.Embedded
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import com.expensetracker.domain.model.OutboxState
import com.expensetracker.domain.model.ParseStatus
import java.time.Instant
import kotlinx.coroutines.flow.Flow

/**
 * Read model for the transactions page. The transaction columns stay embedded
 * so this query needs no schema change; the joined columns are aliased to
 * names that do not collide with [TransactionEntity].
 */
data class TransactionWithSyncRow(
    @Embedded val transaction: TransactionEntity,
    val sender: String?,
    val syncState: OutboxState?,
    val syncAttemptCount: Int?,
    val syncLastError: String?,
    val syncNextAttemptAt: Instant?,
)

@Dao
interface TransactionDao {

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insert(entity: TransactionEntity)

    /** Used by the manual-edit path; all non-editable columns are preserved. */
    @Update
    suspend fun update(entity: TransactionEntity): Int

    @Query("SELECT * FROM transactions WHERE id = :id")
    suspend fun findById(id: String): TransactionEntity?

    @Query("UPDATE transactions SET serverId = :serverId, updatedAt = :updatedAt WHERE id = :id")
    suspend fun updateServerId(id: String, serverId: String, updatedAt: Instant): Int

    @Query("SELECT * FROM transactions WHERE rawSmsId = :rawSmsId ORDER BY createdAt DESC LIMIT 1")
    suspend fun findByRawSmsId(rawSmsId: Long): TransactionEntity?

    @Query("SELECT COUNT(*) FROM transactions")
    suspend fun count(): Int

    @Query("SELECT COUNT(*) FROM transactions")
    fun observeCount(): Flow<Int>

    @Query("SELECT COUNT(*) FROM transactions WHERE parseStatus = :parseStatus")
    suspend fun countByParseStatus(parseStatus: ParseStatus): Int

    /**
     * One page of the filtered feed, newest first. LEFT JOINs keep a
     * transaction visible if its raw row was purged or its outbox row is
     * unexpectedly missing. Null filter arguments mean "no constraint".
     *
     * Pages are expressed as a growing LIMIT rather than OFFSET so the first
     * page stays cheap on a large history; [androidx.room.Query] ordering is
     * stable because the client UUID breaks ties.
     */
    @Query(
        """
        SELECT t.*,
               r.sender AS sender,
               o.state AS syncState,
               o.attemptCount AS syncAttemptCount,
               o.lastError AS syncLastError,
               o.nextAttemptAt AS syncNextAttemptAt
        FROM transactions t
        LEFT JOIN raw_sms r ON r.id = t.rawSmsId
        LEFT JOIN outbox o ON o.entityType = 'TRANSACTION' AND o.entityId = t.id
        WHERE (:bankId IS NULL OR t.bankId = :bankId)
          AND (:fromInstant IS NULL OR t.occurredAt >= :fromInstant)
          AND (:toExclusiveInstant IS NULL OR t.occurredAt < :toExclusiveInstant)
        ORDER BY t.occurredAt DESC, t.createdAt DESC, t.id DESC
        LIMIT :limit
        """,
    )
    fun observePage(
        bankId: String?,
        fromInstant: Instant?,
        toExclusiveInstant: Instant?,
        limit: Int,
    ): Flow<List<TransactionWithSyncRow>>

    /** Total rows matching the same filter, used for "Showing X of Y". */
    @Query(
        """
        SELECT COUNT(*) FROM transactions t
        WHERE (:bankId IS NULL OR t.bankId = :bankId)
          AND (:fromInstant IS NULL OR t.occurredAt >= :fromInstant)
          AND (:toExclusiveInstant IS NULL OR t.occurredAt < :toExclusiveInstant)
        """,
    )
    fun observeFilteredCount(
        bankId: String?,
        fromInstant: Instant?,
        toExclusiveInstant: Instant?,
    ): Flow<Int>

    /** Banks that actually have rows, so the filter never offers an empty option. */
    @Query("SELECT DISTINCT bankId FROM transactions WHERE bankId IS NOT NULL ORDER BY bankId ASC")
    fun observeBankIds(): Flow<List<String>>

    /** Transaction ids currently assigned to a profile; used for tombstone re-queue. */
    @Query("SELECT id FROM transactions WHERE profileId = :profileId")
    suspend fun idsForProfile(profileId: String): List<String>

    /** Transaction ids currently assigned to a category; used for reassign re-queue. */
    @Query("SELECT id FROM transactions WHERE categoryId = :categoryId")
    suspend fun idsForCategory(categoryId: String): List<String>
}
