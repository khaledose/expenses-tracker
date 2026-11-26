package com.expensetracker.data.repository

import com.expensetracker.data.local.MerchantDao
import com.expensetracker.data.local.toDomain
import com.expensetracker.data.local.toEntity
import com.expensetracker.domain.model.Merchant
import java.time.Instant
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

/**
 * Raw merchant storage. The transaction write path (T04) owns creation,
 * category precedence, and alias display; this class only exposes the table.
 */
class MerchantRepository(
    private val merchantDao: MerchantDao,
) {

    fun observeMerchants(): Flow<List<Merchant>> =
        merchantDao.observeActive().map { rows -> rows.map { it.toDomain() } }

    suspend fun listMerchants(): List<Merchant> =
        merchantDao.listActive().map { it.toDomain() }

    suspend fun findById(id: String): Merchant? =
        merchantDao.findActive(id)?.toDomain()

    suspend fun findByNormalizedName(normalizedName: String): Merchant? =
        merchantDao.findActiveByNormalizedName(normalizedName)?.toDomain()

    suspend fun listForCategory(categoryId: String): List<Merchant> =
        merchantDao.listActiveForCategory(categoryId).map { it.toDomain() }

    suspend fun insert(merchant: Merchant) = merchantDao.insert(merchant.toEntity())

    suspend fun update(merchant: Merchant): Boolean =
        merchantDao.update(merchant.toEntity()) > 0

    suspend fun updateAlias(
        id: String,
        alias: String?,
        now: Instant = Instant.now(),
    ): Boolean = merchantDao.updateAlias(id, alias, now) > 0

    suspend fun updateCategory(
        id: String,
        categoryId: String,
        now: Instant = Instant.now(),
    ): Boolean = merchantDao.updateCategory(id, categoryId, now) > 0

    suspend fun reassignCategory(
        categoryId: String,
        destinationId: String,
        now: Instant = Instant.now(),
    ): Int = merchantDao.reassignCategory(categoryId, destinationId, now)

    suspend fun count(): Int = merchantDao.count()
}
