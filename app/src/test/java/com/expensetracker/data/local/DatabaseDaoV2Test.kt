package com.expensetracker.data.local

import com.expensetracker.domain.model.BudgetPeriodType
import com.expensetracker.domain.model.Category
import com.expensetracker.domain.model.ProfileGroupType
import com.expensetracker.domain.model.ReviewReason
import com.expensetracker.domain.model.TransactionOrigin
import java.time.Instant
import java.time.LocalDate
import java.util.UUID
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class DatabaseDaoV2Test {

    private lateinit var database: ExpensesDatabase

    @Before
    fun setUp() {
        database = seededInMemoryDatabase()
    }

    @After
    fun tearDown() {
        database.close()
    }

    @Test
    fun seedingIsIdempotentAndCreatesLookupRows() = runBlocking {
        assertEquals(Category.entries.size, database.categoryDao().count())
        assertEquals(2, database.bankDao().count())
        assertEquals(2, database.bankDao().sendersFor("CIB").size + database.bankDao().sendersFor("HSBC").size)
        assertEquals("Cash starts with a group and no wallet", 0, database.profileDao().count())
        assertNull(database.profileDao().findCash())
        assertNotNull(database.profileGroupDao().findCash())

        DatabaseSeeder.seed(database.openHelper.writableDatabase, TEST_NOW.toEpochMilli())

        assertEquals(Category.entries.size, database.categoryDao().count())
        assertEquals(2, database.bankDao().count())
        assertEquals(2, database.bankDao().sendersFor("CIB").size + database.bankDao().sendersFor("HSBC").size)
        assertEquals("seeding is idempotent for profiles too", 0, database.profileDao().count())
        assertEquals(3, database.profileGroupDao().count())
        assertNotNull(database.profileGroupDao().findCash())
        assertNotNull(database.profileGroupDao().findActive(SeedData.bankProfileGroupId("CIB")))
        assertNotNull(database.profileGroupDao().findActive(SeedData.bankProfileGroupId("HSBC")))
    }

    @Test
    fun seededRowsCarryExpectedFlagsAndKeys() = runBlocking {
        val cib = database.bankDao().findById("CIB")!!
        assertFalse(cib.autoCreated)
        assertFalse(cib.needsSetup)
        assertEquals("CIB", database.bankDao().findByNormalizedSender("CIB")?.id)

        assertNull("No Cash wallet is seeded", database.profileDao().findCash())
        val cashGroup = database.profileGroupDao().findCash()!!
        assertEquals(ProfileGroupType.CASH, cashGroup.type)
        assertFalse(cashGroup.autoCreated)
        assertFalse(cashGroup.needsSetup)

        val shopping = database.categoryDao().findActiveBySystemKey(Category.SHOPPING.name)!!
        assertEquals(SeedData.categoryId(Category.SHOPPING), shopping.id)
        assertEquals("Shopping", shopping.name)
    }

    @Test
    fun transactionRoundTripsV2FieldsAndAllowsNullBank() = runBlocking {
        val rawSmsId = database.rawSmsDao().insert(rawSmsEntity())
        val entity = testTransaction(
            rawSmsId = rawSmsId,
            bankId = null,
            profileId = null,
            categoryId = SeedData.categoryId(Category.SHOPPING),
            origin = TransactionOrigin.MANUAL,
            notes = "cash purchase",
        )
        database.transactionDao().insert(entity)

        val loaded = database.transactionDao().findById(entity.id)!!
        assertEquals(entity, loaded)
        assertNull(loaded.bankId)
        assertEquals(TransactionOrigin.MANUAL, loaded.origin)
        assertEquals("cash purchase", loaded.notes)
        assertEquals(SeedData.categoryId(Category.SHOPPING), loaded.categoryId)
    }

    @Test
    fun bankSenderUniquenessIsNormalized() = runBlocking {
        database.bankDao().insertSender(
            BankSenderEntity(bankId = "CIB", sender = "New Sender", normalizedSender = "NEW SENDER"),
        )
        val duplicate = runCatching {
            database.bankDao().insertSender(
                BankSenderEntity(bankId = "HSBC", sender = "new sender", normalizedSender = "NEW SENDER"),
            )
        }
        assertTrue(duplicate.isFailure)
    }

    @Test
    fun reviewRawSmsIsUnique() = runBlocking {
        val rawSmsId = database.rawSmsDao().insert(rawSmsEntity())
        val first = ReviewItemEntity(
            id = UUID.randomUUID().toString(),
            rawSmsId = rawSmsId,
            reason = ReviewReason.LOW_CONFIDENCE,
            confidence = 0.4,
            parsedJson = null,
            createdAt = TEST_NOW,
        )
        assertTrue(database.reviewDao().insert(first) > 0)
        val second = first.copy(id = UUID.randomUUID().toString())
        assertEquals(-1L, database.reviewDao().insert(second))
        assertEquals(1, database.reviewDao().count())
    }

    @Test
    fun deletingRawSmsCascadesToReviewItem() = runBlocking {
        val rawSmsId = database.rawSmsDao().insert(rawSmsEntity())
        database.reviewDao().insert(
            ReviewItemEntity(
                id = UUID.randomUUID().toString(),
                rawSmsId = rawSmsId,
                reason = ReviewReason.PARSE_FAILURE,
                confidence = 0.0,
                parsedJson = null,
                createdAt = TEST_NOW,
            ),
        )
        database.rawSmsDao().deleteById(rawSmsId)
        assertEquals(0, database.reviewDao().count())
    }

    @Test
    fun rejectedHashAndNotificationKeyAreUnique() = runBlocking {
        assertTrue(database.rejectedMessageDao().insert(rejected("hash-1")) > 0)
        assertEquals(-1L, database.rejectedMessageDao().insert(rejected("hash-1")))
        assertTrue(database.rejectedMessageDao().exists("hash-1"))

        assertTrue(
            database.notificationEventDao().insert(
                NotificationEventEntity("budget:1:2026-11", TEST_NOW),
            ) > 0,
        )
        assertEquals(
            -1L,
            database.notificationEventDao().insert(
                NotificationEventEntity("budget:1:2026-11", TEST_NOW.plusSeconds(1)),
            ),
        )
        assertTrue(database.notificationEventDao().exists("budget:1:2026-11"))
    }

    @Test
    fun budgetRequiresAnExistingCategory() = runBlocking {
        val categoryId = SeedData.categoryId(Category.DINING)
        val budget = BudgetEntity(
            id = UUID.randomUUID().toString(),
            categoryId = categoryId,
            amountMinor = 250_000,
            currency = "EGP",
            periodType = BudgetPeriodType.MONTHLY,
            intervalDays = null,
            startDate = LocalDate.of(2026, 11, 1),
            endDate = null,
            thresholdPercent = 80,
            createdAt = TEST_NOW,
            updatedAt = TEST_NOW,
        )
        database.budgetDao().insert(budget)
        assertEquals(budget, database.budgetDao().findById(budget.id))
        assertEquals(budget, database.budgetDao().findByCategory(categoryId))

        val orphan = budget.copy(
            id = UUID.randomUUID().toString(),
            categoryId = "missing-category",
        )
        assertTrue(runCatching { database.budgetDao().insert(orphan) }.isFailure)
    }

    private fun rejected(hash: String): RejectedMessageEntity = RejectedMessageEntity(
        id = UUID.randomUUID().toString(),
        messageHash = hash,
        createdAt = Instant.parse("2026-11-25T10:00:00Z"),
    )
}
