package com.expensetracker.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import com.expensetracker.domain.model.ProfileGroupType
import java.time.Instant
import kotlinx.coroutines.flow.Flow

@Dao
interface ProfileGroupDao {

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insert(entity: ProfileGroupEntity)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertIgnore(entity: ProfileGroupEntity): Long

    @Update
    suspend fun update(entity: ProfileGroupEntity): Int

    @Query("SELECT * FROM profile_groups WHERE id = :id")
    suspend fun findById(id: String): ProfileGroupEntity?

    @Query("SELECT * FROM profile_groups WHERE id = :id AND deletedAt IS NULL")
    suspend fun findActive(id: String): ProfileGroupEntity?

    @Query("SELECT * FROM profile_groups WHERE type = 'CASH' AND deletedAt IS NULL LIMIT 1")
    suspend fun findCash(): ProfileGroupEntity?

    /** Live group owning a bank. Bank comparison is case-insensitive. */
    @Query(
        """
        SELECT * FROM profile_groups
        WHERE bankId COLLATE NOCASE = :bankId
          AND deletedAt IS NULL
        ORDER BY createdAt ASC, id ASC
        LIMIT 1
        """,
    )
    suspend fun findActiveByBankId(bankId: String): ProfileGroupEntity?

    @Query("SELECT * FROM profile_groups WHERE deletedAt IS NULL ORDER BY type ASC, name ASC, id ASC")
    fun observeActive(): Flow<List<ProfileGroupEntity>>

    @Query("SELECT * FROM profile_groups WHERE deletedAt IS NULL ORDER BY type ASC, name ASC, id ASC")
    suspend fun listActive(): List<ProfileGroupEntity>

    @Query(
        "SELECT * FROM profile_groups WHERE type = :type AND deletedAt IS NULL " +
            "ORDER BY name ASC, id ASC",
    )
    suspend fun listActiveByType(type: ProfileGroupType): List<ProfileGroupEntity>

    @Query("UPDATE profile_groups SET bankId = :bankId, updatedAt = :now WHERE id = :id")
    suspend fun setBankId(id: String, bankId: String?, now: Instant): Int

    @Query("UPDATE profile_groups SET needsSetup = :needsSetup, updatedAt = :now WHERE id = :id")
    suspend fun setNeedsSetup(id: String, needsSetup: Boolean, now: Instant): Int

    @Query("UPDATE profile_groups SET deletedAt = :deletedAt, updatedAt = :now WHERE id = :id")
    suspend fun softDelete(id: String, deletedAt: Instant, now: Instant): Int

    @Query("SELECT COUNT(*) FROM profile_groups WHERE deletedAt IS NULL")
    suspend fun count(): Int
}
