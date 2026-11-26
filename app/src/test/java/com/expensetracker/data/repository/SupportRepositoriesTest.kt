package com.expensetracker.data.repository

import com.expensetracker.data.local.ExpensesDatabase
import com.expensetracker.data.local.SeedData
import com.expensetracker.data.local.TEST_NOW
import com.expensetracker.data.local.rawSmsEntity
import com.expensetracker.data.local.seededInMemoryDatabase
import com.expensetracker.domain.budget.BudgetWriteResult
import com.expensetracker.domain.model.Budget
import com.expensetracker.domain.model.BudgetPeriodType
import com.expensetracker.domain.model.Category
import com.expensetracker.domain.model.RejectedMessage
import com.expensetracker.domain.model.ReviewItem
import com.expensetracker.domain.model.ReviewReason
import java.time.LocalDate
import java.util.UUID
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class SupportRepositoriesTest {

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
    fun reviewInsertIsUniquePerRawSmsAndDeletable() = runBlocking {
        val repository = ReviewRepository(database.reviewDao())
        val rawSmsId = database.rawSmsDao().insert(rawSmsEntity())
        val first = ReviewItem(
            id = UUID.randomUUID().toString(),
            rawSmsId = rawSmsId,
            reason = ReviewReason.LOW_CONFIDENCE,
            confidence = 0.4,
            parsedJson = """{"merchant":"x"}""",
            createdAt = TEST_NOW,
        )

        assertTrue(repository.insert(first))
        assertFalse(repository.insert(first.copy(id = UUID.randomUUID().toString())))
        assertEquals(1, repository.count())
        assertEquals(first, repository.findByRawSmsId(rawSmsId))
        assertEquals(listOf(first), repository.observeAll().first())

        assertTrue(repository.delete(first.id))
        assertEquals(0, repository.count())
        assertNull(repository.findById(first.id))
    }

    @Test
    fun rejectedMessageHashesDedupe() = runBlocking {
        val repository = RejectedMessageRepository(database.rejectedMessageDao())
        val message = RejectedMessage(
            id = UUID.randomUUID().toString(),
            messageHash = "hash-abc",
            createdAt = TEST_NOW,
        )

        assertFalse(repository.exists("hash-abc"))
        assertTrue(repository.insert(message))
        assertFalse(repository.insert(message.copy(id = UUID.randomUUID().toString())))
        assertTrue(repository.exists("hash-abc"))
        assertEquals(1, repository.count())
    }

    @Test
    fun notificationEventsDedupeByKey() = runBlocking {
        val repository = NotificationEventRepository(database.notificationEventDao())

        assertFalse(repository.exists("budget:1:2026-11"))
        assertTrue(repository.record("budget:1:2026-11", TEST_NOW))
        assertFalse(repository.record("budget:1:2026-11", TEST_NOW.plusSeconds(60)))
        assertTrue(repository.exists("budget:1:2026-11"))
        assertEquals(TEST_NOW, repository.find("budget:1:2026-11")?.firedAt)
        assertEquals(1, repository.count())
    }

    @Test
    fun budgetRepositorySupportsMinimalCrud() = runBlocking {
        val repository = RoomBudgetRepository(database, database.budgetDao())
        val budget = Budget(
            id = UUID.randomUUID().toString(),
            categoryId = SeedData.categoryId(Category.DINING),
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

        assertEquals(BudgetWriteResult.Saved, repository.create(budget))
        assertEquals(budget, repository.findById(budget.id))
        assertEquals(budget, repository.findByCategory(budget.categoryId))
        assertEquals(listOf(budget), repository.observeBudgets().first())

        val updated = budget.copy(amountMinor = 300_000, updatedAt = TEST_NOW.plusSeconds(5))
        assertEquals(BudgetWriteResult.Saved, repository.update(updated))
        assertEquals(300_000L, repository.findById(budget.id)?.amountMinor)

        assertTrue(repository.delete(budget.id))
        assertEquals(0, repository.count())
    }
}
