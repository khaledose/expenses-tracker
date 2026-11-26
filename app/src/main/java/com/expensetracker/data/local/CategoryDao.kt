package com.expensetracker.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface CategoryDao {

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insert(entity: CategoryEntity)

    @Update
    suspend fun update(entity: CategoryEntity): Int

    @Query("SELECT * FROM categories WHERE id = :id")
    suspend fun findById(id: String): CategoryEntity?

    /** Resolver path: enum value -> seeded category row. */
    @Query("SELECT * FROM categories WHERE systemKey = :systemKey AND deletedAt IS NULL LIMIT 1")
    suspend fun findActiveBySystemKey(systemKey: String): CategoryEntity?

    /** User-facing lookup; category names are unique case-insensitively. */
    @Query("SELECT * FROM categories WHERE name COLLATE NOCASE = :name AND deletedAt IS NULL LIMIT 1")
    suspend fun findActiveByName(name: String): CategoryEntity?

    @Query("SELECT * FROM categories WHERE deletedAt IS NULL ORDER BY name ASC, id ASC")
    fun observeActive(): Flow<List<CategoryEntity>>

    @Query("SELECT * FROM categories WHERE deletedAt IS NULL ORDER BY name ASC, id ASC")
    suspend fun listActive(): List<CategoryEntity>

    @Query("SELECT COUNT(*) FROM categories WHERE deletedAt IS NULL")
    suspend fun count(): Int
}
