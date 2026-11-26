package com.expensetracker.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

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

    @Query("DELETE FROM review_items WHERE id = :id")
    suspend fun deleteById(id: String): Int
}
