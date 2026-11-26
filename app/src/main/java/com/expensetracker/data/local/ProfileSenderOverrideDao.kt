package com.expensetracker.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface ProfileSenderOverrideDao {

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insert(entity: ProfileSenderOverrideEntity): Long

    @Query("SELECT * FROM profile_sender_overrides WHERE normalizedSender = :normalizedSender LIMIT 1")
    suspend fun findByNormalizedSender(normalizedSender: String): ProfileSenderOverrideEntity?

    @Query("SELECT * FROM profile_sender_overrides WHERE profileId = :profileId ORDER BY id ASC LIMIT 1")
    suspend fun findForProfile(profileId: String): ProfileSenderOverrideEntity?

    @Query("SELECT * FROM profile_sender_overrides WHERE profileId = :profileId ORDER BY id ASC")
    suspend fun listForProfile(profileId: String): List<ProfileSenderOverrideEntity>

    @Query("SELECT * FROM profile_sender_overrides ORDER BY id ASC")
    fun observeAll(): Flow<List<ProfileSenderOverrideEntity>>

    @Query("DELETE FROM profile_sender_overrides WHERE profileId = :profileId")
    suspend fun deleteForProfile(profileId: String): Int

    @Query("DELETE FROM profile_sender_overrides WHERE normalizedSender = :normalizedSender")
    suspend fun deleteByNormalizedSender(normalizedSender: String): Int

    @Query("SELECT COUNT(*) FROM profile_sender_overrides")
    suspend fun count(): Int
}
