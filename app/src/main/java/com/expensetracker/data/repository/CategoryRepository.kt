package com.expensetracker.data.repository

import com.expensetracker.data.local.CategoryDao
import com.expensetracker.data.local.toDomain
import com.expensetracker.data.local.toEntity
import com.expensetracker.data.sync.SyncOutboxWriter
import com.expensetracker.domain.model.Category
import com.expensetracker.domain.model.CategoryRecord
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

/**
 * Category rows plus the parser-enum resolver.
 *
 * The [Category] enum remains the parser/LLM vocabulary; `systemKey` on each
 * seeded row is the enum name, and [resolve] maps it back to the stable row.
 */
class CategoryRepository(
    private val categoryDao: CategoryDao,
    private val syncOutboxWriter: SyncOutboxWriter,
) {

    fun observeCategories(): Flow<List<CategoryRecord>> =
        categoryDao.observeActive().map { rows -> rows.map { it.toDomain() } }

    suspend fun listCategories(): List<CategoryRecord> =
        categoryDao.listActive().map { it.toDomain() }

    suspend fun findById(id: String): CategoryRecord? = categoryDao.findById(id)?.toDomain()

    /** Maps a parser enum to its seeded row, or null if it was removed. */
    suspend fun resolve(category: Category): CategoryRecord? =
        categoryDao.findActiveBySystemKey(category.name)?.toDomain()

    suspend fun findByName(name: String): CategoryRecord? =
        categoryDao.findActiveByName(name)?.toDomain()

    suspend fun insert(category: CategoryRecord) {
        categoryDao.insert(category.toEntity())
        syncOutboxWriter.enqueueCategory(category.id, category.updatedAt)
    }

    suspend fun update(category: CategoryRecord): Boolean {
        if (categoryDao.update(category.toEntity()) <= 0) return false
        syncOutboxWriter.enqueueCategory(category.id, category.updatedAt)
        return true
    }

    suspend fun count(): Int = categoryDao.count()
}
