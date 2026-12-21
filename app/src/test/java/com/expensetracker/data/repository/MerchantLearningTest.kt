package com.expensetracker.data.repository

import com.expensetracker.data.local.MerchantEntity
import com.expensetracker.data.local.SeedData
import com.expensetracker.data.local.TEST_NOW
import com.expensetracker.data.local.seededInMemoryDatabase
import com.expensetracker.data.local.testTransaction
import com.expensetracker.domain.model.Category
import java.util.UUID
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The write side of merchant category learning. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class MerchantLearningTest {

    private val groceries = SeedData.categoryId(Category.GROCERIES)
    private val other = SeedData.categoryId(Category.OTHER)

    @Test
    fun rememberingATransactionUpdatesItsMerchantCategory() = runBlocking {
        val database = seededInMemoryDatabase()
        try {
            val merchant = merchant(id = "merchant-carrefour", normalizedName = "CARREFOUR MAADI")
            database.merchantDao().insert(merchant)

            val transaction = testTransaction(
                id = UUID.fromString("11111111-1111-1111-1111-111111111111"),
                categoryId = groceries,
            ).copy(merchantId = merchant.id)
            database.transactionDao().insert(transaction)

            val service = MerchantLearningService(database.transactionDao(), database.merchantDao())
            assertTrue(service.rememberFromTransaction(transaction.id))

            assertEquals(groceries, database.merchantDao().findById(merchant.id)?.categoryId)
        } finally {
            database.close()
        }
    }

    @Test
    fun aTransactionWithoutAMerchantIsANoOp() = runBlocking {
        val database = seededInMemoryDatabase()
        try {
            val transaction = testTransaction(
                id = UUID.fromString("22222222-2222-2222-2222-222222222222"),
                categoryId = groceries,
            )
            database.transactionDao().insert(transaction)

            val service = MerchantLearningService(database.transactionDao(), database.merchantDao())
            assertFalse(service.rememberFromTransaction(transaction.id))
        } finally {
            database.close()
        }
    }

    @Test
    fun aMissingTransactionIsANoOp() = runBlocking {
        val database = seededInMemoryDatabase()
        try {
            val service = MerchantLearningService(database.transactionDao(), database.merchantDao())
            assertFalse(service.rememberFromTransaction("does-not-exist"))
        } finally {
            database.close()
        }
    }

    @Test
    fun aBranchVariantResolvesThroughTheMerchantKey() = runBlocking {
        val database = seededInMemoryDatabase()
        try {
            val dao = database.merchantDao()
            dao.insert(merchant(id = "merchant-carrefour", normalizedName = "CARREFOUR MAADI"))

            assertNotNull(dao.findActiveByMerchantKey("CARREFOUR"))
            assertNull(dao.findActiveByMerchantKey("SPINNEYS"))
            // The exact identity still wins first, as before v7.
            assertNotNull(dao.findActiveByNormalizedName("CARREFOUR MAADI"))
        } finally {
            database.close()
        }
    }

    private fun merchant(id: String, normalizedName: String): MerchantEntity = MerchantEntity(
        id = id,
        name = normalizedName,
        normalizedName = normalizedName,
        alias = null,
        categoryId = other,
        createdAt = TEST_NOW,
        updatedAt = TEST_NOW,
        merchantKey = com.expensetracker.domain.parse.MerchantKey.of(normalizedName),
    )
}
