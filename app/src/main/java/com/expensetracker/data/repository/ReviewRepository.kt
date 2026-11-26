package com.expensetracker.data.repository

import com.expensetracker.data.local.ReviewDao
import com.expensetracker.data.local.toDomain
import com.expensetracker.data.local.toEntity
import com.expensetracker.domain.model.ReviewItem
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

/**
 * Review queue storage. `rawSmsId` is unique, so [insert] returns false when
 * the same message is already awaiting review (duplicate delivery, double
 * tap). Approval/rejection routing is T06.
 */
class ReviewRepository(
    private val reviewDao: ReviewDao,
) {

    suspend fun insert(item: ReviewItem): Boolean = reviewDao.insert(item.toEntity()) != -1L

    suspend fun findById(id: String): ReviewItem? = reviewDao.findById(id)?.toDomain()

    suspend fun findByRawSmsId(rawSmsId: Long): ReviewItem? =
        reviewDao.findByRawSmsId(rawSmsId)?.toDomain()

    suspend fun list(): List<ReviewItem> = reviewDao.list().map { it.toDomain() }

    fun observeAll(): Flow<List<ReviewItem>> =
        reviewDao.observeAll().map { rows -> rows.map { it.toDomain() } }

    fun observeCount(): Flow<Int> = reviewDao.observeCount()

    suspend fun count(): Int = reviewDao.count()

    suspend fun delete(id: String): Boolean = reviewDao.deleteById(id) > 0
}
