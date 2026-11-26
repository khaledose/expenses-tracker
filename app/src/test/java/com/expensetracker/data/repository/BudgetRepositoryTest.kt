package com.expensetracker.data.repository

import com.expensetracker.data.local.ExpensesDatabase
import com.expensetracker.data.local.SeedData
import com.expensetracker.data.local.TEST_NOW
import com.expensetracker.data.local.seededInMemoryDatabase
import com.expensetracker.data.local.testTransaction
import com.expensetracker.domain.budget.BudgetPeriods
import com.expensetracker.domain.budget.BudgetValidationError
import com.expensetracker.domain.budget.BudgetWriteResult
import com.expensetracker.domain.model.Budget
import com.expensetracker.domain.model.BudgetPeriodType
import com.expensetracker.domain.model.Category
import com.expensetracker.domain.model.Direction
import java.time.Instant
import java.time.LocalDate
import java.util.UUID
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class BudgetRepositoryTest {

    private lateinit var database: ExpensesDatabase

    @Before
    fun setUp() {
        database = seededInMemoryDatabase()
    }

    @After
    fun tearDown() {
        database.close()
    }

    private fun repository(): RoomBudgetRepository =
        RoomBudgetRepository(database, database.budgetDao())

    private fun budget(
        category: Category = Category.GROCERIES,
        amountMinor: Long = 100_000L,
        type: BudgetPeriodType = BudgetPeriodType.MONTHLY,
        intervalDays: Int? = null,
        start: LocalDate = LocalDate.of(2026, 11, 1),
        end: LocalDate? = null,
        threshold: Int = 80,
    ): Budget = Budget(
        id = UUID.randomUUID().toString(),
        categoryId = SeedData.categoryId(category),
        amountMinor = amountMinor,
        currency = "EGP",
        periodType = type,
        intervalDays = intervalDays,
        startDate = start,
        endDate = end,
        thresholdPercent = threshold,
        createdAt = TEST_NOW,
        updatedAt = TEST_NOW,
    )

    private fun invalid(vararg errors: BudgetValidationError): BudgetWriteResult =
        BudgetWriteResult.Invalid(errors.sortedBy { it.ordinal })

    @Test
    fun oneBudgetPerCategoryIsEnforcedGlobally() = runBlocking {
        val repository = repository()
        val first = budget()
        assertEquals(BudgetWriteResult.Saved, repository.create(first))

        val duplicate = budget(amountMinor = 200_000L)
        assertEquals(
            invalid(BudgetValidationError.DUPLICATE_CATEGORY),
            repository.create(duplicate),
        )
        assertEquals(1, repository.count())
        assertEquals(first, repository.findByCategory(first.categoryId))
    }

    @Test
    fun updateCannotMoveOntoAnotherBudgetsCategory() = runBlocking {
        val repository = repository()
        val groceries = budget(Category.GROCERIES)
        val dining = budget(Category.DINING)
        repository.create(groceries)
        repository.create(dining)

        val moved = groceries.copy(
            categoryId = dining.categoryId,
            updatedAt = TEST_NOW.plusSeconds(1),
        )
        assertEquals(
            invalid(BudgetValidationError.DUPLICATE_CATEGORY),
            repository.update(moved),
        )
        assertEquals(Category.GROCERIES.name, categoryKeyOf(repository.findById(groceries.id)!!))
    }

    @Test
    fun updateOfTheSameCategoryIsAllowedAndKeepsOneRow() = runBlocking {
        val repository = repository()
        val original = budget()
        repository.create(original)

        val updated = original.copy(
            amountMinor = 150_000L,
            thresholdPercent = 90,
            updatedAt = TEST_NOW.plusSeconds(1),
        )
        assertEquals(BudgetWriteResult.Saved, repository.update(updated))
        assertEquals(updated, repository.findById(original.id))
        assertEquals(1, repository.count())
    }

    @Test
    fun updateOfAMissingBudgetReportsNotFound() = runBlocking {
        assertEquals(
            invalid(BudgetValidationError.NOT_FOUND),
            repository().update(budget()),
        )
    }

    @Test
    fun shapeValidationCoversEveryPeriodBranch() = runBlocking {
        val repository = repository()

        assertEquals(
            invalid(
                BudgetValidationError.AMOUNT_NOT_POSITIVE,
                BudgetValidationError.CURRENCY_INVALID,
                BudgetValidationError.THRESHOLD_OUT_OF_RANGE,
            ),
            repository.create(
                budget(amountMinor = 0L, threshold = 0).copy(currency = "NOPE"),
            ),
        )
        assertEquals(
            invalid(BudgetValidationError.CATEGORY_REQUIRED),
            repository.create(budget().copy(categoryId = " ")),
        )
        assertEquals(
            invalid(BudgetValidationError.CATEGORY_NOT_FOUND),
            repository.create(budget().copy(categoryId = "missing")),
        )
        assertEquals(
            invalid(BudgetValidationError.END_DATE_REQUIRED),
            repository.create(budget(type = BudgetPeriodType.FIXED)),
        )
        assertEquals(
            invalid(BudgetValidationError.END_BEFORE_START),
            repository.create(
                budget(
                    type = BudgetPeriodType.FIXED,
                    start = LocalDate.of(2026, 11, 10),
                    end = LocalDate.of(2026, 11, 1),
                ),
            ),
        )
        assertEquals(
            invalid(BudgetValidationError.INTERVAL_REQUIRED),
            repository.create(budget(type = BudgetPeriodType.EVERY_N_DAYS)),
        )
        assertEquals(
            invalid(BudgetValidationError.UNEXPECTED_INTERVAL),
            repository.create(
                budget(type = BudgetPeriodType.MONTHLY, intervalDays = 10),
            ),
        )
        assertEquals(
            invalid(BudgetValidationError.UNEXPECTED_END_DATE),
            repository.create(
                budget(type = BudgetPeriodType.WEEKLY, end = LocalDate.of(2026, 12, 1)),
            ),
        )
        assertEquals(0, repository.count())
    }

    @Test
    fun validFixedAndEveryNBudgetsPersist() = runBlocking {
        val repository = repository()
        val fixed = budget(
            category = Category.SHOPPING,
            type = BudgetPeriodType.FIXED,
            start = LocalDate.of(2026, 11, 1),
            end = LocalDate.of(2026, 11, 20),
        )
        val everyN = budget(
            category = Category.DINING,
            type = BudgetPeriodType.EVERY_N_DAYS,
            intervalDays = 14,
            start = LocalDate.of(2026, 11, 10),
        )

        assertEquals(BudgetWriteResult.Saved, repository.create(fixed))
        assertEquals(BudgetWriteResult.Saved, repository.create(everyN))
        assertEquals(fixed, repository.findById(fixed.id))
        assertEquals(everyN, repository.findById(everyN.id))
    }

    @Test
    fun deleteRemovesTheBudgetAndFreesTheCategory() = runBlocking {
        val repository = repository()
        val first = budget()
        repository.create(first)

        assertTrue(repository.delete(first.id))
        assertEquals(0, repository.count())
        assertEquals(BudgetWriteResult.Saved, repository.create(budget()))
    }

    @Test
    fun spendExcludesCreditsTransfersAndCashWithdrawalsAndFiltersCategory() = runBlocking {
        val store = RoomBudgetSpendStore(database.transactionDao())
        val groceries = SeedData.categoryId(Category.GROCERIES)
        val dining = SeedData.categoryId(Category.DINING)
        val monthly = BudgetPeriods.periodFor(budget(), LocalDate.of(2026, 11, 15))!!

        insert(UUID.randomUUID().toString(), groceries, Direction.DEBIT, 40_000L, "2026-11-05T10:00:00Z")
        insert(UUID.randomUUID().toString(), groceries, Direction.DEBIT, 10_000L, "2026-11-25T10:00:00Z")
        insert(UUID.randomUUID().toString(), groceries, Direction.CREDIT, 20_000L, "2026-11-06T10:00:00Z")
        insert(
            UUID.randomUUID().toString(),
            groceries,
            Direction.DEBIT,
            30_000L,
            "2026-11-07T10:00:00Z",
            category = Category.TRANSFER,
        )
        insert(
            UUID.randomUUID().toString(),
            groceries,
            Direction.DEBIT,
            15_000L,
            "2026-11-08T10:00:00Z",
            category = Category.CASH_WITHDRAWAL,
        )
        // Different category is ignored even though it is a debit.
        insert(UUID.randomUUID().toString(), dining, Direction.DEBIT, 90_000L, "2026-11-09T10:00:00Z")
        // Outside the November Cairo window.
        insert(UUID.randomUUID().toString(), groceries, Direction.DEBIT, 50_000L, "2026-10-31T21:59:59Z")
        insert(UUID.randomUUID().toString(), groceries, Direction.DEBIT, 60_000L, "2026-11-30T22:00:00Z")
        // Cairo midnight boundary: 22:00 UTC on 31 October is 1 November 00:00.
        insert(UUID.randomUUID().toString(), groceries, Direction.DEBIT, 5_000L, "2026-10-31T22:00:00Z")
        // Profile is irrelevant: budgets are global across profiles.
        insert(
            UUID.randomUUID().toString(),
            groceries,
            Direction.DEBIT,
            1_000L,
            "2026-11-10T10:00:00Z",
            profileId = "profile-1",
        )

        val spend = store.spend(
            categoryId = groceries,
            fromInstant = monthly.startInstant,
            toExclusiveInstant = monthly.endExclusiveInstant,
        )
        assertEquals(56_000L, spend.debitMinor)
        assertEquals(20_000L, spend.creditMinor)
    }

    @Test
    fun spendWindowDoesNotLeakBetweenPeriods() = runBlocking {
        val store = RoomBudgetSpendStore(database.transactionDao())
        val groceries = SeedData.categoryId(Category.GROCERIES)
        val monthly = budget()

        insert(UUID.randomUUID().toString(), groceries, Direction.DEBIT, 40_000L, "2026-11-30T10:00:00Z")
        insert(UUID.randomUUID().toString(), groceries, Direction.DEBIT, 70_000L, "2026-12-02T10:00:00Z")

        val november = BudgetPeriods.periodFor(monthly, LocalDate.of(2026, 11, 15))!!
        val december = BudgetPeriods.periodFor(monthly, LocalDate.of(2026, 12, 15))!!

        assertEquals(
            40_000L,
            store.spend(groceries, november.startInstant, november.endExclusiveInstant)
                .debitMinor,
        )
        assertEquals(
            70_000L,
            store.spend(groceries, december.startInstant, december.endExclusiveInstant)
                .debitMinor,
        )
        assertEquals(november.endExclusiveInstant, december.startInstant)
    }

    private suspend fun insert(
        id: String,
        categoryId: String,
        direction: Direction,
        amountMinor: Long,
        occurredAt: String,
        category: Category = Category.GROCERIES,
        profileId: String? = null,
    ) {
        database.transactionDao().insert(
            testTransaction(
                id = UUID.fromString(id),
                category = category,
                categoryId = categoryId,
                amountMinor = amountMinor,
                profileId = profileId,
            ).copy(
                direction = direction,
                occurredAt = Instant.parse(occurredAt),
            ),
        )
    }

    private suspend fun categoryKeyOf(budget: Budget): String =
        database.categoryDao().findById(budget.categoryId)?.systemKey ?: ""
}
