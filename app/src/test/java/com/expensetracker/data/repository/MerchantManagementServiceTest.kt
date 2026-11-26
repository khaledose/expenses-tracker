package com.expensetracker.data.repository

import com.expensetracker.data.local.CategoryEntity
import com.expensetracker.data.local.ExpensesDatabase
import com.expensetracker.data.local.MerchantEntity
import com.expensetracker.data.local.SeedData
import com.expensetracker.data.local.seededInMemoryDatabase
import com.expensetracker.domain.model.Category
import com.expensetracker.domain.model.MerchantValidationError
import com.expensetracker.domain.model.MerchantWriteResult
import java.time.Instant
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * T05 merchant editing: alias trim/clear, the 120-character bound, active
 * category validation, identity preservation, and timestamp movement.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class MerchantManagementServiceTest {

    private lateinit var database: ExpensesDatabase
    private lateinit var service: MerchantManagementService

    private val now: Instant = Instant.parse("2026-11-26T10:00:00Z")
    private val later: Instant = now.plusSeconds(60)
    private val shoppingId = SeedData.categoryId(Category.SHOPPING)
    private val diningId = SeedData.categoryId(Category.DINING)
    private val merchantId = "merchant-flash"

    @Before
    fun setUp() {
        database = seededInMemoryDatabase()
        service = MerchantManagementService(
            merchantDao = database.merchantDao(),
            categoryDao = database.categoryDao(),
        )
        runBlocking { insertMerchant() }
    }

    @After
    fun tearDown() {
        database.close()
    }

    private suspend fun insertMerchant(
        alias: String? = null,
        categoryId: String = shoppingId,
    ) {
        database.merchantDao().insert(
            MerchantEntity(
                id = merchantId,
                name = "Flash Technolog",
                normalizedName = "FLASH TECHNOLOG",
                alias = alias,
                categoryId = categoryId,
                createdAt = now,
                updatedAt = now,
            ),
        )
    }

    private suspend fun stored() = requireNotNull(database.merchantDao().findById(merchantId))

    @Test
    fun aliasIsTrimmedAndSavedWithANewTimestamp() = runBlocking {
        val result = service.update(
            merchantId = merchantId,
            alias = "  Flash  ",
            categoryId = shoppingId,
            now = later,
        )

        assertTrue(result is MerchantWriteResult.Saved)
        val merchant = (result as MerchantWriteResult.Saved).merchant
        assertEquals("Flash", merchant.alias)
        assertEquals(later, merchant.updatedAt)
        val stored = stored()
        assertEquals("Flash", stored.alias)
        assertEquals(later, stored.updatedAt)
        assertEquals(now, stored.createdAt)
    }

    @Test
    fun blankAliasClearsIt() = runBlocking {
        service.update(merchantId, "Temporary", shoppingId, now = now.plusSeconds(30))
        val result = service.update(
            merchantId = merchantId,
            alias = "   ",
            categoryId = shoppingId,
            now = later,
        )

        assertTrue(result is MerchantWriteResult.Saved)
        assertNull((result as MerchantWriteResult.Saved).merchant.alias)
        assertNull(stored().alias)
    }

    @Test
    fun aliasOverTheLimitIsRejectedWithoutWriting() = runBlocking {
        val tooLong = "x".repeat(MerchantManagementService.ALIAS_MAX_LENGTH + 1)

        val result = service.update(merchantId, tooLong, diningId, now = later)

        assertEquals(
            MerchantWriteResult.Invalid(listOf(MerchantValidationError.ALIAS_TOO_LONG)),
            result,
        )
        val stored = stored()
        assertNull(stored.alias)
        assertEquals(shoppingId, stored.categoryId)
        assertEquals(now, stored.updatedAt)
    }

    @Test
    fun aliasAtExactlyTheLimitIsAccepted() = runBlocking {
        val alias = "x".repeat(MerchantManagementService.ALIAS_MAX_LENGTH)

        val result = service.update(merchantId, alias, shoppingId, now = later)

        assertTrue(result is MerchantWriteResult.Saved)
        assertEquals(alias, (result as MerchantWriteResult.Saved).merchant.alias)
    }

    @Test
    fun categoryMustBePresentAndActive() = runBlocking {
        assertEquals(
            MerchantWriteResult.Invalid(listOf(MerchantValidationError.CATEGORY_REQUIRED)),
            service.update(merchantId, null, null, now = later),
        )
        assertEquals(
            MerchantWriteResult.Invalid(listOf(MerchantValidationError.CATEGORY_REQUIRED)),
            service.update(merchantId, null, "  ", now = later),
        )
        assertEquals(
            MerchantWriteResult.Invalid(listOf(MerchantValidationError.CATEGORY_NOT_FOUND)),
            service.update(merchantId, null, "category-missing", now = later),
        )

        val tombstonedId = "category-tombstoned"
        database.categoryDao().insert(
            CategoryEntity(
                id = tombstonedId,
                systemKey = null,
                name = "Old",
                icon = "other",
                color = "#006B57",
                createdAt = now,
                updatedAt = now,
                deletedAt = now,
            ),
        )
        assertEquals(
            MerchantWriteResult.Invalid(listOf(MerchantValidationError.CATEGORY_NOT_FOUND)),
            service.update(merchantId, null, tombstonedId, now = later),
        )

        assertEquals(shoppingId, stored().categoryId)
        assertEquals(now, stored().updatedAt)
    }

    @Test
    fun editKeepsIdentityAndDoesNotCreateADuplicate() = runBlocking {
        val result = service.update(merchantId, "Flash", diningId, now = later)

        assertTrue(result is MerchantWriteResult.Saved)
        val merchant = (result as MerchantWriteResult.Saved).merchant
        assertEquals(merchantId, merchant.id)
        assertEquals("Flash Technolog", merchant.name)
        assertEquals("FLASH TECHNOLOG", merchant.normalizedName)
        assertEquals(diningId, merchant.categoryId)
        assertEquals(1, database.merchantDao().count())
        assertEquals(1, database.merchantDao().listActive().size)
    }

    @Test
    fun missingMerchantReturnsNotFound() = runBlocking {
        assertEquals(
            MerchantWriteResult.Invalid(listOf(MerchantValidationError.NOT_FOUND)),
            service.update("merchant-missing", "Alias", shoppingId, now = later),
        )
    }

    @Test
    fun errorMessagesAreUserFacing() {
        assertEquals(
            "Use 120 characters or fewer.",
            MerchantValidationError.ALIAS_TOO_LONG.message,
        )
        assertEquals("Choose a category.", MerchantValidationError.CATEGORY_REQUIRED.message)
        assertEquals(
            "That category no longer exists.",
            MerchantValidationError.CATEGORY_NOT_FOUND.message,
        )
    }
}
