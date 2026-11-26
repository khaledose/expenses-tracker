package com.expensetracker.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.expensetracker.domain.model.ReviewReason
import java.time.Instant
import kotlinx.coroutines.flow.Flow

/**
 * Review row with the safe sender/time projection. Never includes the SMS
 * body, so a review list cannot accidentally render message text.
 */
data class ReviewStatusRow(
    val id: String,
    val rawSmsId: Long,
    val sender: String,
    val receivedAt: Instant,
    val reason: ReviewReason,
    val confidence: Double,
    val createdAt: Instant,
)

@Dao
interface ReviewDao {

    /**
     * Returns the new row id, or -1 when either the id or the unique rawSmsId
     * already exists. Callers use this to make review creation idempotent.
     */
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insert(entity: ReviewItemEntity): Long

    @Query("SELECT * FROM review_items WHERE id = :id")
    suspend fun findById(id: String): ReviewItemEntity?

    @Query("SELECT * FROM review_items WHERE rawSmsId = :rawSmsId")
    suspend fun findByRawSmsId(rawSmsId: Long): ReviewItemEntity?

    @Query("SELECT * FROM review_items ORDER BY createdAt DESC, id DESC")
    fun observeAll(): Flow<List<ReviewItemEntity>>

    @Query("SELECT * FROM review_items ORDER BY createdAt DESC, id DESC")
    suspend fun list(): List<ReviewItemEntity>

    @Query("SELECT COUNT(*) FROM review_items")
    suspend fun count(): Int

    @Query("SELECT COUNT(*) FROM review_items")
    fun observeCount(): Flow<Int>

    @Query("SELECT COUNT(*) FROM review_items WHERE reason = :reason")
    fun observeCountByReason(reason: ReviewReason): Flow<Int>

    @Query(
        """
        SELECT v.id AS id,
               v.rawSmsId AS rawSmsId,
               r.sender AS sender,
               r.receivedAt AS receivedAt,
               v.reason AS reason,
               v.confidence AS confidence,
               v.createdAt AS createdAt
        FROM review_items v
        INNER JOIN raw_sms r ON r.id = v.rawSmsId
        WHERE v.reason = :reason
        ORDER BY v.createdAt DESC, v.id DESC
        LIMIT :limit
        """,
    )
    fun observeStatusRows(reason: ReviewReason, limit: Int): Flow<List<ReviewStatusRow>>

    @Query("DELETE FROM review_items WHERE id = :id")
    suspend fun deleteById(id: String): Int
}
