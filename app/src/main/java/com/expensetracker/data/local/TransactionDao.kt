package com.expensetracker.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.expensetracker.domain.model.ParseStatus
import java.time.Instant
import kotlinx.coroutines.flow.Flow

@Dao
interface TransactionDao {

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insert(entity: TransactionEntity)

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
}
