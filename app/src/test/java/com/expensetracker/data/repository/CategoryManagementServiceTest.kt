package com.expensetracker.data.repository

import com.expensetracker.data.local.BudgetEntity
import com.expensetracker.data.local.ExpensesDatabase
import com.expensetracker.data.local.TEST_NOW
import com.expensetracker.data.local.seededInMemoryDatabase
import com.expensetracker.data.local.testTransaction
import com.expensetracker.data.sync.DefaultSyncOutboxWriter
import com.expensetracker.domain.model.BudgetPeriodType
import com.expensetracker.domain.model.Category
import com.expensetracker.domain.model.CategoryBudgetDisposition
import com.expensetracker.domain.model.CategoryDeleteResult
import com.expensetracker.domain.model.CategoryValidationError
import com.expensetracker.domain.model.OutboxEntityType
import com.expensetracker.domain.model.OutboxState
import java.time.LocalDate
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
class CategoryManagementServiceTest {

    private lateinit var database: ExpensesDatabase
    private lateinit var service: CategoryManagementService

    @Before
    fun setUp() {
        database = seededInMemoryDatabase()
        service = CategoryManagementService(
            database = database,
            categoryDao = database.categoryDao(),
            transactionDao = database.transactionDao(),
            merchantDao = database.merchantDao(),
            budgetDao = database.budgetDao(),
            syncOutboxWriter = DefaultSyncOutboxWriter(
                database = database,
                outboxDao = database.outboxDao(),
                transactionDao = database.transactionDao(),
            ),
        )
    }

    @After
    fun tearDown() {
        database.close()
    }

    private suspend fun categoryId(category: Category): String =
        requireNotNull(
            database.categoryDao().findActiveBySystemKey(category.name),
        ).id

    private suspend fun insertTransaction(categoryId: String): String {
        val entity = testTransaction(categoryId = categoryId)
        database.transactionDao().insert(entity)
        return entity.id
    }

    private suspend fun insertBudget(categoryId: String, id: String = "budget-$categoryId") {
        database.budgetDao().insert(
            BudgetEntity(
                id = id,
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
            ),
        )
    }

    private fun deleted(result: CategoryDeleteResult): CategoryDeleteResult.Deleted {
        assertTrue("expected Deleted, was $result", result is CategoryDeleteResult.Deleted)
        return result as CategoryDeleteResult.Deleted
    }

    private fun errors(result: CategoryDeleteResult): List<CategoryValidationError> {
        assertTrue("expected Invalid, was $result", result is CategoryDeleteResult.Invalid)
        return (result as CategoryDeleteResult.Invalid).errors
    }

    @Test
    fun deleteMovesTransactionsAndBudgetAndQueuesEverything() = runBlocking {
        val groceries = categoryId(Category.GROCERIES)
        val dining = categoryId(Category.DINING)
        val movedOne = insertTransaction(groceries)
        val movedTwo = insertTransaction(groceries)
        val untouched = insertTransaction(dining)
        insertBudget(groceries)

        val result = deleted(
            service.deleteAndReassign(
                categoryId = groceries,
                destinationId = dining,
                budgetDisposition = CategoryBudgetDisposition.MOVE_TO_DESTINATION,
                now = TEST_NOW.plusSeconds(60),
            ),
        )

        assertEquals(2, result.transactionsMoved)
        assertTrue(result.budgetMoved)
        assertFalse(result.budgetDeleted)

        assertEquals(dining, database.transactionDao().findById(movedOne)?.categoryId)
        assertEquals(dining, database.transactionDao().findById(movedTwo)?.categoryId)
        assertEquals(dining, database.transactionDao().findById(untouched)?.categoryId)
        assertEquals(TEST_NOW.plusSeconds(60), database.transactionDao().findById(movedOne)?.updatedAt)
        assertEquals(0, database.transactionDao().countForCategory(groceries))
        assertEquals(0, database.transactionDao().countOrphanCategoryReferences())

        val budget = requireNotNull(database.budgetDao().findById("budget-$groceries"))
        assertEquals(dining, budget.categoryId)
        assertEquals(1, database.budgetDao().count())

        // Source is a tombstone, so the parser resolver no longer returns it.
        assertNotNull(database.categoryDao().findById(groceries)?.deletedAt)
        assertNull(database.categoryDao().findActiveBySystemKey(Category.GROCERIES.name))

        // The tombstone and both moved transactions are pending sync.
        val tombstone = database.outboxDao()
            .findByEntity(OutboxEntityType.CATEGORY, groceries)
        assertEquals(OutboxState.PENDING, tombstone?.state)
        listOf(movedOne, movedTwo).forEach { id ->
            val row = database.outboxDao()
                .findByEntity(OutboxEntityType.TRANSACTION, id)
            assertEquals("transaction $id was not re-queued", OutboxState.PENDING, row?.state)
        }
    }

    @Test
    fun deleteReassignsMerchantMappingsToTheDestination() = runBlocking {
        val groceries = categoryId(Category.GROCERIES)
        val dining = categoryId(Category.DINING)
        database.merchantDao().insert(
            com.expensetracker.data.local.MerchantEntity(
                id = "merchant-grocer",
                name = "Corner Grocer",
                normalizedName = "CORNER GROCER",
                alias = "Grocer",
                categoryId = groceries,
                createdAt = TEST_NOW,
                updatedAt = TEST_NOW,
            ),
        )
        insertTransaction(groceries)

        deleted(
            service.deleteAndReassign(
                categoryId = groceries,
                destinationId = dining,
                budgetDisposition = CategoryBudgetDisposition.DELETE,
                now = TEST_NOW.plusSeconds(60),
            ),
        )

        val merchant = requireNotNull(database.merchantDao().findById("merchant-grocer"))
        assertEquals(dining, merchant.categoryId)
        assertEquals("Grocer", merchant.alias)
        assertEquals(TEST_NOW.plusSeconds(60), merchant.updatedAt)
        assertEquals(0, database.merchantDao().listActiveForCategory(groceries).size)
    }

    @Test
    fun deleteCanRemoveTheBudgetInsteadOfMovingIt() = runBlocking {
        val groceries = categoryId(Category.GROCERIES)
        val dining = categoryId(Category.DINING)
        insertTransaction(groceries)
        insertBudget(groceries)

        val result = deleted(
            service.deleteAndReassign(
                categoryId = groceries,
                destinationId = dining,
                budgetDisposition = CategoryBudgetDisposition.DELETE,
            ),
        )

        assertTrue(result.budgetDeleted)
        assertFalse(result.budgetMoved)
        assertNull(database.budgetDao().findById("budget-$groceries"))
        assertEquals(0, database.budgetDao().count())
        assertEquals(0, database.transactionDao().countOrphanCategoryReferences())
    }

    @Test
    fun movingOntoACategoryThatAlreadyHasABudgetRollsBackEverything() = runBlocking {
        val groceries = categoryId(Category.GROCERIES)
        val dining = categoryId(Category.DINING)
        val transactionId = insertTransaction(groceries)
        insertBudget(groceries, id = "budget-source")
        insertBudget(dining, id = "budget-destination")

        val result = service.deleteAndReassign(
            categoryId = groceries,
            destinationId = dining,
            budgetDisposition = CategoryBudgetDisposition.MOVE_TO_DESTINATION,
        )

        assertEquals(
            listOf(CategoryValidationError.DESTINATION_BUDGET_EXISTS),
            errors(result),
        )
        // Nothing moved, nothing tombstoned, no outbox rows.
        assertEquals(groceries, database.transactionDao().findById(transactionId)?.categoryId)
        assertNull(database.categoryDao().findById(groceries)?.deletedAt)
        assertEquals(groceries, database.budgetDao().findById("budget-source")?.categoryId)
        assertEquals(0, database.outboxDao().count())

        // Deleting the budget instead is accepted.
        deleted(
            service.deleteAndReassign(
                categoryId = groceries,
                destinationId = dining,
                budgetDisposition = CategoryBudgetDisposition.DELETE,
            ),
        )
        assertEquals(0, database.transactionDao().countOrphanCategoryReferences())
    }

    @Test
    fun otherIsTheProtectedParserFallback() = runBlocking {
        val other = categoryId(Category.OTHER)
        val destination = categoryId(Category.DINING)
        val transactionId = insertTransaction(other)

        val result = service.deleteAndReassign(
            categoryId = other,
            destinationId = destination,
            budgetDisposition = CategoryBudgetDisposition.DELETE,
        )

        assertEquals(
            listOf(CategoryValidationError.OTHER_PROTECTED),
            errors(result),
        )
        assertNull(database.categoryDao().findById(other)?.deletedAt)
        assertEquals(other, database.transactionDao().findById(transactionId)?.categoryId)
        assertEquals(0, database.outboxDao().count())
    }

    @Test
    fun destinationMissingSameOrUnknownIsRejectedBeforeAnyWrite() = runBlocking {
        val dining = categoryId(Category.DINING)
        val transactionId = insertTransaction(dining)

        assertEquals(
            listOf(CategoryValidationError.DESTINATION_REQUIRED),
            errors(
                service.deleteAndReassign(
                    categoryId = dining,
                    destinationId = null,
                    budgetDisposition = CategoryBudgetDisposition.MOVE_TO_DESTINATION,
                ),
            ),
        )
        assertEquals(
            listOf(CategoryValidationError.DESTINATION_REQUIRED),
            errors(
                service.deleteAndReassign(
                    categoryId = dining,
                    destinationId = "  ",
                    budgetDisposition = CategoryBudgetDisposition.MOVE_TO_DESTINATION,
                ),
            ),
        )
        assertEquals(
            listOf(CategoryValidationError.DESTINATION_SAME),
            errors(
                service.deleteAndReassign(
                    categoryId = dining,
                    destinationId = dining,
                    budgetDisposition = CategoryBudgetDisposition.MOVE_TO_DESTINATION,
                ),
            ),
        )
        assertEquals(
            listOf(CategoryValidationError.DESTINATION_NOT_FOUND),
            errors(
                service.deleteAndReassign(
                    categoryId = dining,
                    destinationId = "no-such-category",
                    budgetDisposition = CategoryBudgetDisposition.MOVE_TO_DESTINATION,
                ),
            ),
        )
        assertEquals(
            listOf(CategoryValidationError.NOT_FOUND),
            errors(
                service.deleteAndReassign(
                    categoryId = "no-such-category",
                    destinationId = dining,
                    budgetDisposition = CategoryBudgetDisposition.MOVE_TO_DESTINATION,
                ),
            ),
        )

        assertNull(database.categoryDao().findById(dining)?.deletedAt)
        assertEquals(dining, database.transactionDao().findById(transactionId)?.categoryId)
        assertEquals(0, database.outboxDao().count())
    }

    @Test
    fun deletingAnUnusedCategoryStillTombstonesIt() = runBlocking {
        val travel = categoryId(Category.TRAVEL)
        val dining = categoryId(Category.DINING)

        val result = deleted(
            service.deleteAndReassign(
                categoryId = travel,
                destinationId = dining,
                budgetDisposition = CategoryBudgetDisposition.DELETE,
            ),
        )

        assertEquals(0, result.transactionsMoved)
        assertFalse(result.budgetMoved)
        assertFalse(result.budgetDeleted)
        assertNotNull(database.categoryDao().findById(travel)?.deletedAt)
        assertEquals(0, database.transactionDao().countOrphanCategoryReferences())
    }
}
