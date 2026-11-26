package com.expensetracker.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query

@Dao
interface RejectedMessageDao {

    /** Returns the new row id, or -1 when the hash is already recorded. */
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insert(entity: RejectedMessageEntity): Long

    @Query("SELECT EXISTS(SELECT 1 FROM rejected_messages WHERE messageHash = :messageHash)")
    suspend fun exists(messageHash: String): Boolean

    @Query("SELECT * FROM rejected_messages WHERE messageHash = :messageHash LIMIT 1")
    suspend fun findByHash(messageHash: String): RejectedMessageEntity?

    @Query("SELECT COUNT(*) FROM rejected_messages")
    suspend fun count(): Int
}
