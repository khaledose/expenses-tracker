package com.expensetracker.notifications

import android.content.Context
import com.expensetracker.data.local.ExpensesDatabase
import com.expensetracker.data.local.SeedData
import com.expensetracker.data.local.TEST_NOW
import com.expensetracker.data.local.seededInMemoryDatabase
import com.expensetracker.data.local.testTransaction
import com.expensetracker.data.local.toDomain
import com.expensetracker.data.notifications.DataStoreNotificationDedupeStore
import com.expensetracker.data.repository.CategoryRepository
import com.expensetracker.data.repository.RoomBudgetRepository
import com.expensetracker.data.repository.RoomBudgetSpendStore
import com.expensetracker.data.settings.SettingsRepository
import com.expensetracker.domain.model.Budget
import com.expensetracker.domain.model.BudgetPeriodType
import com.expensetracker.domain.model.Category
import com.expensetracker.domain.model.Direction
import com.expensetracker.domain.model.Transaction
import com.expensetracker.testing.InMemoryPreferencesDataStore
import com.expensetracker.testing.NoOpSyncOutboxWriter
import java.time.Instant
import java.time.LocalDate
import java.util.UUID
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
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
class BudgetAlertEvaluatorTest {

    private lateinit var database: ExpensesDatabase
    private lateinit var settingsRepository: SettingsRepository
    private lateinit var notifier: RecordingNotifier
    private lateinit var evaluator: BudgetAlertEvaluator
    private lateinit var groceriesCategoryId: String

    private val today = LocalDate.of(2026, 11, 26)

    @Before
    fun setUp() {
        database = seededInMemoryDatabase()
        settingsRepository = SettingsRepository(InMemoryPreferencesDataStore())
        notifier = RecordingNotifier()
        val coordinator = NotificationCoordinator(
            settingsRepository = settingsRepository,
            dedupeStore = DataStoreNotificationDedupeStore(InMemoryPreferencesDataStore()),
            notifier = notifier,
            permissionChecker = FakeNotificationPermissionChecker(granted = true),
            contentFactory = NotificationContentFactory(
                RuntimeEnvironment.getApplication() as Context,
            ),
        )
        groceriesCategoryId = SeedData.categoryId(Category.GROCERIES)
        evaluator = BudgetAlertEvaluator(
            budgetRepository = RoomBudgetRepository(database, database.budgetDao()),
            categoryRepository = CategoryRepository(database.categoryDao(), NoOpSyncOutboxWriter),
            spendStore = RoomBudgetSpendStore(database.transactionDao()),
            coordinator = coordinator,
        )
    }

    @After
    fun tearDown() {
        database.close()
    }

    private fun budget(
        type: BudgetPeriodType = BudgetPeriodType.MONTHLY,
        amountMinor: Long = 100_000L,
        thresholdPercent: Int = 80,
        start: LocalDate = LocalDate.of(2026, 11, 1),
        end: LocalDate? = null,
    ): Budget = Budget(
        id = UUID.randomUUID().toString(),
        categoryId = groceriesCategoryId,
        amountMinor = amountMinor,
        currency = "EGP",
        periodType = type,
        intervalDays = null,
        startDate = start,
        endDate = end,
        thresholdPercent = thresholdPercent,
        createdAt = TEST_NOW,
        updatedAt = TEST_NOW,
    )

    private fun addSpend(
        amountMinor: Long,
        occurredAt: String,
        direction: Direction = Direction.DEBIT,
        category: Category = Category.GROCERIES,
        categoryId: String = groceriesCategoryId,
    ) {
        runBlocking {
            database.transactionDao().insert(
                testTransaction(
                    category = category,
                    categoryId = categoryId,
                    amountMinor = amountMinor,
                ).copy(
                    direction = direction,
                    occurredAt = Instant.parse(occurredAt),
                ),
            )
        }
    }

    @Test
    fun nearLimitFiresOncePerPeriodAndResetsInTheNextPeriod() = runBlocking {
        val budget = budget()
        addSpend(85_000L, "2026-11-05T10:00:00Z")

        val first = evaluator.evaluate(budget, today)
        assertEquals(BudgetAlertKind.NEAR_LIMIT, first.kind)
        assertEquals("MONTHLY:2026-11", first.periodKey)
        assertTrue(first.fired)
        assertEquals(1, notifier.posted.size)
        assertEquals(NotificationType.BUDGET_NEAR_LIMIT, notifier.posted.single().type)

        // Same period: the coordinator's dedupe suppresses a second post.
        val duplicate = evaluator.evaluate(budget, today)
        assertEquals(BudgetAlertKind.NEAR_LIMIT, duplicate.kind)
        assertFalse(duplicate.fired)
        assertEquals(1, notifier.posted.size)

        addSpend(85_000L, "2026-12-05T10:00:00Z")
        val december = evaluator.evaluate(budget, LocalDate.of(2026, 12, 10))
        assertEquals(BudgetAlertKind.NEAR_LIMIT, december.kind)
        assertEquals("MONTHLY:2026-12", december.periodKey)
        assertTrue(december.fired)
        assertEquals(2, notifier.posted.size)
    }

    @Test
    fun budgetAtOrOverItsAmountFiresOnlyExceeded() = runBlocking {
        val budget = budget()
        addSpend(100_000L, "2026-11-05T10:00:00Z")

        val outcome = evaluator.evaluate(budget, today)
        assertEquals(BudgetAlertKind.EXCEEDED, outcome.kind)
        assertTrue(outcome.fired)
        assertEquals(
            listOf(NotificationType.BUDGET_EXCEEDED),
            notifier.posted.map { it.type },
        )

        addSpend(1L, "2026-11-06T10:00:00Z")
        val again = evaluator.evaluate(budget, today)
        assertEquals(BudgetAlertKind.EXCEEDED, again.kind)
        assertFalse(again.fired)
        assertEquals(1, notifier.posted.size)
    }

    @Test
    fun nearThenExceededInTheSamePeriodFiresEachKindOnce() = runBlocking {
        val budget = budget()
        addSpend(85_000L, "2026-11-05T10:00:00Z")
        assertTrue(evaluator.evaluate(budget, today).fired)

        addSpend(20_000L, "2026-11-06T10:00:00Z")
        assertTrue(evaluator.evaluate(budget, today).fired)
        assertFalse(evaluator.evaluate(budget, today).fired)

        assertEquals(
            listOf(
                NotificationType.BUDGET_NEAR_LIMIT,
                NotificationType.BUDGET_EXCEEDED,
            ),
            notifier.posted.map { it.type },
        )
    }

    @Test
    fun belowThresholdPostsNothing() = runBlocking {
        val budget = budget()
        addSpend(50_000L, "2026-11-05T10:00:00Z")

        val outcome = evaluator.evaluate(budget, today)
        assertEquals(BudgetAlertKind.BELOW_THRESHOLD, outcome.kind)
        assertFalse(outcome.fired)
        assertTrue(notifier.posted.isEmpty())
    }

    @Test
    fun endedFixedBudgetDoesNotAlert() = runBlocking {
        val fixed = budget(
            type = BudgetPeriodType.FIXED,
            start = LocalDate.of(2026, 11, 1),
            end = LocalDate.of(2026, 11, 20),
        )
        addSpend(150_000L, "2026-11-10T10:00:00Z")

        val outcome = evaluator.evaluate(fixed, today)
        assertEquals(BudgetAlertKind.NO_ACTIVE_PERIOD, outcome.kind)
        assertFalse(outcome.fired)
        assertTrue(notifier.posted.isEmpty())
    }

    @Test
    fun creditsTransfersAndCashWithdrawalsDoNotTriggerAnAlert() = runBlocking {
        // The evaluator reads budgets from the repository, so persist it.
        val stored = budget()
        RoomBudgetRepository(database, database.budgetDao()).create(stored)

        addSpend(150_000L, "2026-11-05T10:00:00Z", direction = Direction.CREDIT)
        addSpend(150_000L, "2026-11-06T10:00:00Z", category = Category.TRANSFER)
        addSpend(
            150_000L,
            "2026-11-07T10:00:00Z",
            category = Category.CASH_WITHDRAWAL,
            categoryId = SeedData.categoryId(Category.CASH_WITHDRAWAL),
        )

        val outcome = evaluator.evaluate(stored, today)
        assertEquals(BudgetAlertKind.BELOW_THRESHOLD, outcome.kind)
        assertTrue(notifier.posted.isEmpty())
    }

    @Test
    fun transactionHookUsesTheTransactionsCairoDateAndFiltersNonSpend() = runBlocking {
        val repository = RoomBudgetRepository(database, database.budgetDao())
        val stored = budget()
        repository.create(stored)

        // December spend that pushes the December cycle over the limit.
        addSpend(99_000L, "2026-12-02T10:00:00Z")
        val debit = insertTransaction(
            amountMinor = 2_000L,
            occurredAt = "2026-12-05T10:00:00Z",
        )
        val outcome = evaluator.evaluateTransaction(debit)
        assertEquals(BudgetAlertKind.EXCEEDED, outcome?.kind)
        assertEquals("MONTHLY:2026-12", outcome?.periodKey)
        assertTrue(outcome?.fired == true)

        assertNull(
            evaluator.evaluateTransaction(
                insertTransaction(
                    amountMinor = 5_000L,
                    occurredAt = "2026-12-05T10:00:00Z",
                    direction = Direction.CREDIT,
                ),
            ),
        )
        assertNull(
            evaluator.evaluateTransaction(
                insertTransaction(
                    amountMinor = 5_000L,
                    occurredAt = "2026-12-05T10:00:00Z",
                    category = Category.TRANSFER,
                    categoryId = SeedData.categoryId(Category.TRANSFER),
                ),
            ),
        )
        assertNull(
            evaluator.evaluateTransaction(
                insertTransaction(
                    amountMinor = 5_000L,
                    occurredAt = "2026-12-05T10:00:00Z",
                    category = Category.CASH_WITHDRAWAL,
                    categoryId = SeedData.categoryId(Category.CASH_WITHDRAWAL),
                ),
            ),
        )
        assertNull(
            evaluator.evaluateTransaction(
                insertTransaction(
                    amountMinor = 5_000L,
                    occurredAt = "2026-12-05T10:00:00Z",
                    categoryId = SeedData.categoryId(Category.DINING),
                ),
            ),
        )
    }

    @Test
    fun lateUtcTransactionIsEvaluatedInTheNextCairoDayAndMonth() = runBlocking {
        val repository = RoomBudgetRepository(database, database.budgetDao())
        repository.create(budget())
        // 30 November 22:30 UTC is 1 December 00:30 in Cairo.
        addSpend(85_000L, "2026-11-30T23:00:00Z")
        val transaction = insertTransaction(
            amountMinor = 1_000L,
            occurredAt = "2026-11-30T22:30:00Z",
        )

        val outcome = evaluator.evaluateTransaction(transaction)
        assertEquals("MONTHLY:2026-12", outcome?.periodKey)
        assertEquals(BudgetAlertKind.NEAR_LIMIT, outcome?.kind)
    }

    @Test
    fun disabledToggleSuppressesThePost() = runBlocking {
        settingsRepository.setBudgetNearLimitEnabled(false)
        val budget = budget()
        addSpend(85_000L, "2026-11-05T10:00:00Z")

        val outcome = evaluator.evaluate(budget, today)
        assertEquals(BudgetAlertKind.NEAR_LIMIT, outcome.kind)
        assertFalse(outcome.fired)
        assertTrue(notifier.posted.isEmpty())
    }

    @Test
    fun dailyEvaluatorRunsEveryStoredBudget() = runBlocking {
        val repository = RoomBudgetRepository(database, database.budgetDao())
        repository.create(budget())
        addSpend(85_000L, "2026-11-05T10:00:00Z")

        DailyBudgetNotificationEvaluator(evaluator).evaluate(today)

        assertEquals(1, notifier.posted.size)
        assertEquals(NotificationType.BUDGET_NEAR_LIMIT, notifier.posted.single().type)
    }

    private fun insertTransaction(
        amountMinor: Long,
        occurredAt: String,
        direction: Direction = Direction.DEBIT,
        category: Category = Category.GROCERIES,
        categoryId: String = groceriesCategoryId,
    ): Transaction {
        val entity = testTransaction(
            category = category,
            categoryId = categoryId,
            amountMinor = amountMinor,
        ).copy(direction = direction, occurredAt = Instant.parse(occurredAt))
        runBlocking { database.transactionDao().insert(entity) }
        return entity.toDomain()
    }
}
