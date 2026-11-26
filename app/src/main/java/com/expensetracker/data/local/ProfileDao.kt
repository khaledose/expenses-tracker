package com.expensetracker.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import java.time.Instant
import kotlinx.coroutines.flow.Flow

@Dao
interface ProfileDao {

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insert(entity: ProfileEntity)

    @Update
    suspend fun update(entity: ProfileEntity): Int

    @Query("SELECT * FROM profiles WHERE id = :id")
    suspend fun findById(id: String): ProfileEntity?

    @Query("SELECT * FROM profiles WHERE id = :id AND deletedAt IS NULL")
    suspend fun findActive(id: String): ProfileEntity?

    /**
     * Live wallet for a group + last4. This is the group-aware uniqueness
     * contract: last4 is exact and soft-deleted rows are ignored so a replaced
     * card can be re-created.
     */
    @Query(
        """
        SELECT * FROM profiles
        WHERE groupId = :groupId
          AND last4 = :last4
          AND deletedAt IS NULL
        LIMIT 1
        """,
    )
    suspend fun findActiveByGroupAndLast4(groupId: String, last4: String): ProfileEntity?

    /**
     * Live profile for a bank + last4. Kept for the bank-based compatibility
     * seam. Bank comparison is case-insensitive; last4 is exact.
     */
    @Query(
        """
        SELECT * FROM profiles
        WHERE bankId COLLATE NOCASE = :bankId
          AND last4 = :last4
          AND deletedAt IS NULL
        LIMIT 1
        """,
    )
    suspend fun findActiveByBankAndLast4(bankId: String, last4: String): ProfileEntity?

    @Query("SELECT * FROM profiles WHERE type = 'CASH' AND deletedAt IS NULL LIMIT 1")
    suspend fun findCash(): ProfileEntity?

    @Query("SELECT * FROM profiles WHERE bankId = :bankId AND deletedAt IS NULL ORDER BY name ASC")
    suspend fun listActiveForBank(bankId: String): List<ProfileEntity>

    @Query("SELECT * FROM profiles WHERE groupId = :groupId AND deletedAt IS NULL ORDER BY name ASC")
    suspend fun listActiveForGroup(groupId: String): List<ProfileEntity>

    @Query("SELECT COUNT(*) FROM profiles WHERE groupId = :groupId AND deletedAt IS NULL")
    suspend fun countActiveForGroup(groupId: String): Int

    @Query("SELECT * FROM profiles WHERE deletedAt IS NULL ORDER BY name ASC, id ASC")
    fun observeActive(): Flow<List<ProfileEntity>>

    @Query("SELECT * FROM profiles WHERE deletedAt IS NULL ORDER BY name ASC, id ASC")
    suspend fun listActive(): List<ProfileEntity>

    @Query("UPDATE profiles SET needsSetup = :needsSetup, updatedAt = :now WHERE id = :id")
    suspend fun setNeedsSetup(id: String, needsSetup: Boolean, now: Instant): Int

    @Query("UPDATE profiles SET deletedAt = :deletedAt, updatedAt = :now WHERE id = :id")
    suspend fun softDelete(id: String, deletedAt: Instant, now: Instant): Int

    @Query("UPDATE transactions SET profileId = :targetProfileId, updatedAt = :now WHERE profileId = :sourceProfileId")
    suspend fun moveTransactions(
        sourceProfileId: String,
        targetProfileId: String,
        now: Instant,
    ): Int

    @Query("UPDATE transactions SET profileId = NULL, updatedAt = :now WHERE profileId = :profileId")
    suspend fun unassignTransactions(profileId: String, now: Instant): Int

    /** Ids captured before unassigning, so those rows can be re-queued for sync. */
    @Query("SELECT id FROM transactions WHERE profileId = :profileId")
    suspend fun idsForProfile(profileId: String): List<String>

    /**
     * Soft-deleted profiles may be re-created with the same (bankId, last4),
     * so uniqueness for live rows is a repository concern. This count is used
     * by the repository transaction to document the invariant in tests.
     */
    @Query(
        """
        SELECT COUNT(*) FROM profiles
        WHERE bankId COLLATE NOCASE = :bankId
          AND last4 = :last4
          AND deletedAt IS NULL
        """,
    )
    suspend fun countActiveByBankAndLast4(bankId: String, last4: String): Int

    @Query(
        """
        SELECT COUNT(*) FROM profiles
        WHERE groupId = :groupId
          AND last4 = :last4
          AND deletedAt IS NULL
        """,
    )
    suspend fun countActiveByGroupAndLast4(groupId: String, last4: String): Int

    @Query("SELECT COUNT(*) FROM profiles WHERE deletedAt IS NULL")
    suspend fun count(): Int
}
