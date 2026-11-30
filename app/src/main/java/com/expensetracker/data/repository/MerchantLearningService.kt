package com.expensetracker.data.repository

import com.expensetracker.data.local.MerchantDao
import com.expensetracker.data.local.TransactionDao
import java.time.Instant
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Closes the merchant learning loop.
 *
 * `merchants.categoryId` is already authoritative on automatic ingestion: once a
 * merchant row exists, [TransactionRepository.resolveMerchant] files new rows
 * under that category instead of the parser guess. What was missing is the write
 * side — a correction only changed the one transaction it was applied to.
 *
 * Approving a review item is the moment a human confirms a category, so that is
 * where the mapping is remembered. The transaction keeps the category it was
 * saved with (approval uses `MerchantCategoryMode.EXPLICIT`); the merchant row is
 * updated afterwards so the next SMS from the same merchant lands correctly.
 */
@Singleton
class MerchantLearningService @Inject constructor(
    private val transactionDao: TransactionDao,
    private val merchantDao: MerchantDao,
) {

    /**
     * Remembers the category of the transaction's merchant.
     *
     * No-op when the transaction has no merchant or no category, which is the
     * normal case for a manual row or an InstaPay transfer. Returns true when a
     * merchant row was updated.
     */
    suspend fun rememberFromTransaction(
        transactionId: String,
        now: Instant = Instant.now(),
    ): Boolean {
        val transaction = transactionDao.findById(transactionId) ?: return false
        val merchantId = transaction.merchantId ?: return false
        val categoryId = transaction.categoryId ?: return false
        return merchantDao.updateCategory(merchantId, categoryId, now) > 0
    }
}
