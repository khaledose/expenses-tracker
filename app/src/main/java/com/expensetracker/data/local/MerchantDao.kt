package com.expensetracker.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import java.time.Instant
import kotlinx.coroutines.flow.Flow

@Dao
interface MerchantDao {

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insert(entity: MerchantEntity)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertIgnore(entity: MerchantEntity): Long

    @Update
    suspend fun update(entity: MerchantEntity): Int

    @Query("SELECT * FROM merchants WHERE id = :id")
    suspend fun findById(id: String): MerchantEntity?

    @Query("SELECT * FROM merchants WHERE id = :id AND deletedAt IS NULL")
    suspend fun findActive(id: String): MerchantEntity?

    @Query("SELECT * FROM merchants WHERE normalizedName = :normalizedName AND deletedAt IS NULL LIMIT 1")
    suspend fun findActiveByNormalizedName(normalizedName: String): MerchantEntity?

    /**
     * Branch-tolerant lookup: a merchant key matches every spelling that shares
     * the same head, so a correction on one branch applies to the others.
     */
    @Query(
        "SELECT * FROM merchants WHERE merchantKey = :merchantKey AND deletedAt IS NULL " +
            "ORDER BY updatedAt DESC LIMIT 1",
    )
    suspend fun findActiveByMerchantKey(merchantKey: String): MerchantEntity?

    @Query("SELECT * FROM merchants WHERE deletedAt IS NULL ORDER BY name ASC, id ASC")
    fun observeActive(): Flow<List<MerchantEntity>>

    @Query("SELECT * FROM merchants WHERE deletedAt IS NULL ORDER BY name ASC, id ASC")
    suspend fun listActive(): List<MerchantEntity>

    @Query("SELECT * FROM merchants WHERE categoryId = :categoryId AND deletedAt IS NULL")
    suspend fun listActiveForCategory(categoryId: String): List<MerchantEntity>

    @Query("UPDATE merchants SET alias = :alias, updatedAt = :now WHERE id = :id")
    suspend fun updateAlias(id: String, alias: String?, now: Instant): Int

    @Query("UPDATE merchants SET categoryId = :categoryId, updatedAt = :now WHERE id = :id")
    suspend fun updateCategory(id: String, categoryId: String, now: Instant): Int

    @Query("UPDATE merchants SET categoryId = :destinationId, updatedAt = :now WHERE categoryId = :categoryId")
    suspend fun reassignCategory(categoryId: String, destinationId: String, now: Instant): Int

    @Query("UPDATE merchants SET deletedAt = :deletedAt, updatedAt = :now WHERE id = :id")
    suspend fun softDelete(id: String, deletedAt: Instant, now: Instant): Int

    @Query("SELECT COUNT(*) FROM merchants WHERE deletedAt IS NULL")
    suspend fun count(): Int
}
