package com.expensetracker.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.expensetracker.domain.model.ReviewReason
import java.time.Instant
import kotlinx.coroutines.flow.Flow

/**
 * Received-message row for Processing & sync status. Deliberately excludes the
 * SMS body: this projection can only ever show sender, time, and state.
 */
data class RawSmsStatusRow(
    val id: Long,
    val sender: String,
    val receivedAt: Instant,
    val hasTransaction: Boolean,
    val reviewReason: ReviewReason?,
)

@Dao
interface RawSmsDao {

    /** Returns the new row id, or -1 when the fingerprint already exists. */
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insert(entity: RawSmsEntity): Long

    @Query("SELECT * FROM raw_sms WHERE fingerprint = :fingerprint LIMIT 1")
    suspend fun findByFingerprint(fingerprint: String): RawSmsEntity?

    @Query("SELECT * FROM raw_sms WHERE id = :id")
    suspend fun findById(id: Long): RawSmsEntity?

    @Query("DELETE FROM raw_sms WHERE id = :id")
    suspend fun deleteById(id: Long): Int

    @Query("SELECT COUNT(*) FROM raw_sms")
    suspend fun count(): Int

    @Query("SELECT COUNT(*) FROM raw_sms")
    fun observeCount(): Flow<Int>

    /**
     * Newest received messages with their parse state, without selecting the
     * encrypted body. Used only by the Processing & sync status list.
     */
    @Query(
        """
        SELECT r.id AS id,
               r.sender AS sender,
               r.receivedAt AS receivedAt,
               CASE WHEN EXISTS(
                   SELECT 1 FROM transactions t WHERE t.rawSmsId = r.id
               ) THEN 1 ELSE 0 END AS hasTransaction,
               (SELECT v.reason FROM review_items v
                WHERE v.rawSmsId = r.id LIMIT 1) AS reviewReason
        FROM raw_sms r
        ORDER BY r.receivedAt DESC, r.id DESC
        LIMIT :limit
        """,
    )
    fun observeStatusRows(limit: Int): Flow<List<RawSmsStatusRow>>
}
