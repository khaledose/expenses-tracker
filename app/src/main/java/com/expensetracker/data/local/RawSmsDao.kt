package com.expensetracker.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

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
}
