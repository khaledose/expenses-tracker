package com.expensetracker.data.repository

import com.expensetracker.data.local.ExpensesDatabase
import com.expensetracker.data.local.SeedData
import com.expensetracker.data.local.TEST_NOW
import com.expensetracker.data.local.seededInMemoryDatabase
import com.expensetracker.data.local.testTransaction
import com.expensetracker.domain.budget.BudgetStanding
import com.expensetracker.domain.dashboard.DashboardCategories
import com.expensetracker.domain.dashboard.DashboardDateRange
import com.expensetracker.domain.dashboard.DashboardTotals
import com.expensetracker.domain.model.Budget
import com.expensetracker.domain.model.BudgetPeriodType
import com.expensetracker.domain.model.Category
import com.expensetracker.domain.model.Direction
import com.expensetracker.domain.model.ProfileFilter
import com.expensetracker.testing.NoOpSyncOutboxWriter
import java.time.Instant
import java.time.LocalDate
import java.util.UUID
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class DashboardRepositoryTest {

    private lateinit var database: ExpensesDatabase
    private lateinit var repository: RoomDashboardRepository
    private lateinit var budgetRepository: RoomBudgetRepository

    private val today: LocalDate = LocalDate.of(2026, 11, 25)

    @Before
    fun setUp() {
        database = seededInMemoryDatabase()
        budgetRepository = RoomBudgetRepository(database, database.budgetDao())
        val profileRepository = ProfileRepository(
            database = database,
            profileDao = database.profileDao(),
            bankDao = database.bankDao(),
            profileGroupDao = database.profileGroupDao(),
            syncOutboxWriter = NoOpSyncOutboxWriter,
        )
        repository = RoomDashboardRepository(
            dashboardDao = database.dashboardDao(),
            profileRepository = profileRepository,
            budgetRepository = budgetRepository,
            categoryRepository = CategoryRepository(
                database.categoryDao(),
                NoOpSyncOutboxWriter,
            ),
            spendStore = RoomBudgetSpendStore(database.transactionDao()),
        )
    }

    @After
    fun tearDown() {
        database.close()
    }

    @Test
    fun d8ExcludesTransfersAndCashWithdrawalsAndCreditsNeverReduceSpend() = runBlocking {
        insert(category = Category.SHOPPING, amountMinor = 10_000L)
        insert(category = Category.TRANSFER, amountMinor = 50_000L)
        insert(category = Category.CASH_WITHDRAWAL, amountMinor = 70_000L)
        insert(
            category = Category.INCOME,
            direction = Direction.CREDIT,
            amountMinor = 100_000L,
        )
        insert(
            category = Category.OTHER,
            direction = Direction.UNKNOWN,
            amountMinor = 9_000L,
        )
        insert(category = Category.SHOPPING, amountMinor = 20_000L, currency = "USD")

        val totals = repository.observeTotals(
            profile = ProfileFilter.All,
            currency = "EGP",
            range = DashboardDateRange.ALL_TIME,
        ).first()

        assertEquals(DashboardTotals(debitMinor = 10_000L, debitCount = 1, creditMinor = 100_000L), totals)

        val categories = repository.observeCategorySpend(
            profile = ProfileFilter.All,
            currency = "EGP",
            range = DashboardDateRange.ALL_TIME,
        ).first()

        assertEquals(1, categories.size)
        assertEquals(SeedData.categoryId(Category.SHOPPING), categories.single().categoryId)
        assertEquals("Shopping", categories.single().name)
        assertEquals(10_000L, categories.single().spendMinor)
        assertEquals(1, categories.single().count)

        val daily = repository.observeDailySpend(
            profile = ProfileFilter.All,
            currency = "EGP",
            range = DashboardDateRange.ALL_TIME,
        ).first()

        assertEquals(1, daily.size)
        assertEquals(LocalDate.of(2026, 11, 25), daily.single().day)
        assertEquals(10_000L, daily.single().spendMinor)
        assertEquals(1, daily.single().count)

        val usd = repository.observeTotals(
            profile = ProfileFilter.All,
            currency = "USD",
            range = DashboardDateRange.ALL_TIME,
        ).first()

        assertEquals(DashboardTotals(debitMinor = 20_000L, debitCount = 1, creditMinor = 0L), usd)
    }

    @Test
    fun totalsRefreshLiveWhenATransactionIsAdded() = runBlocking {
        insert(category = Category.SHOPPING, amountMinor = 1_000L)
        val range = DashboardDateRange.ALL_TIME

        assertEquals(
            1_000L,
            repository.observeTotals(ProfileFilter.All, "EGP", range).first().debitMinor,
        )

        insert(category = Category.DINING, amountMinor = 500L)

        val updated = withTimeout(5_000) {
            repository.observeTotals(ProfileFilter.All, "EGP", range)
                .first { it.debitMinor == 1_500L }
        }
        assertEquals(2, updated.debitCount)
    }

    @Test
    fun emptyDatabaseReturnsZeroesAndNoBounds() = runBlocking {
        val range = DashboardDateRange.ALL_TIME

        assertEquals(
            DashboardTotals.EMPTY,
            repository.observeTotals(ProfileFilter.All, "EGP", range).first(),
        )
        assertTrue(repository.observeCategorySpend(ProfileFilter.All, "EGP", range).first().isEmpty())
        assertTrue(repository.observeDailySpend(ProfileFilter.All, "EGP", range).first().isEmpty())
        assertTrue(repository.observeCurrencies(ProfileFilter.All).first().isEmpty())
        assertTrue(repository.observeDataBounds(ProfileFilter.All, "EGP").first().isEmpty)
        assertTrue(
            repository.observeBudgetSummary("EGP") { today }.first().isEmpty,
        )
    }

    @Test
    fun profileFiltersAndHalfOpenCairoWindow() = runBlocking {
        // 2026-11-24T22:00Z is 2026-11-25 00:00 in Cairo (UTC+2 in November).
        insert(
            category = Category.SHOPPING,
            amountMinor = 100L,
            profileId = "profile-1",
            occurredAt = Instant.parse("2026-11-24T22:00:00Z"),
            occurredOn = LocalDate.of(2026, 11, 25),
        )
        insert(
            category = Category.SHOPPING,
            amountMinor = 200L,
            profileId = "profile-1",
            occurredAt = Instant.parse("2026-11-25T21:59:59Z"),
            occurredOn = LocalDate.of(2026, 11, 25),
        )
        insert(
            category = Category.SHOPPING,
            amountMinor = 300L,
            profileId = "profile-1",
            occurredAt = Instant.parse("2026-11-24T21:59:59Z"),
            occurredOn = LocalDate.of(2026, 11, 24),
        )
        insert(
            category = Category.SHOPPING,
            amountMinor = 400L,
            profileId = "profile-1",
            occurredAt = Instant.parse("2026-11-25T22:00:00Z"),
            occurredOn = LocalDate.of(2026, 11, 26),
        )
        insert(
            category = Category.SHOPPING,
            amountMinor = 500L,
            profileId = "profile-2",
            occurredAt = Instant.parse("2026-11-25T10:00:00Z"),
            occurredOn = LocalDate.of(2026, 11, 25),
        )
        insert(
            category = Category.SHOPPING,
            amountMinor = 600L,
            profileId = null,
            occurredAt = Instant.parse("2026-11-25T10:00:00Z"),
            occurredOn = LocalDate.of(2026, 11, 25),
        )

        val dayRange = DashboardDateRange(
            from = LocalDate.of(2026, 11, 25),
            toInclusive = LocalDate.of(2026, 11, 25),
        )

        val selected = repository.observeTotals(
            profile = ProfileFilter.Selected("profile-1"),
            currency = "EGP",
            range = dayRange,
        ).first()
        assertEquals(DashboardTotals(300L, 2, 0L), selected)

        val unassigned = repository.observeTotals(
            profile = ProfileFilter.Unassigned,
            currency = "EGP",
            range = dayRange,
        ).first()
        assertEquals(DashboardTotals(600L, 1, 0L), unassigned)

        val all = repository.observeTotals(
            profile = ProfileFilter.All,
            currency = "EGP",
            range = dayRange,
        ).first()
        assertEquals(DashboardTotals(1_400L, 4, 0L), all)

        val selectedDaily = repository.observeDailySpend(
            profile = ProfileFilter.Selected("profile-1"),
            currency = "EGP",
            range = dayRange,
        ).first()
        assertEquals(1, selectedDaily.size)
        assertEquals(LocalDate.of(2026, 11, 25), selectedDaily.single().day)
        assertEquals(300L, selectedDaily.single().spendMinor)
        assertEquals(2, selectedDaily.single().count)

        val unassignedCategories = repository.observeCategorySpend(
            profile = ProfileFilter.Unassigned,
            currency = "EGP",
            range = dayRange,
        ).first()
        assertEquals(1, unassignedCategories.size)
        assertEquals(600L, unassignedCategories.single().spendMinor)
        assertEquals(1, unassignedCategories.single().count)

        val bounds = repository.observeDataBounds(
            profile = ProfileFilter.Selected("profile-1"),
            currency = "EGP",
        ).first()
        assertEquals(LocalDate.of(2026, 11, 24), bounds.earliestDay)
        assertEquals(LocalDate.of(2026, 11, 26), bounds.latestDay)
    }

    @Test
    fun currenciesAreDistinctSortedAndScopedToTheProfile() = runBlocking {
        insert(category = Category.SHOPPING, amountMinor = 100L, currency = "EGP")
        insert(category = Category.SHOPPING, amountMinor = 200L, currency = "USD")
        insert(category = Category.SHOPPING, amountMinor = 300L, currency = "EUR")
        insert(
            category = Category.SHOPPING,
            amountMinor = 400L,
            currency = "USD",
            profileId = "profile-usd",
        )

        assertEquals(
            listOf("EGP", "EUR", "USD"),
            repository.observeCurrencies(ProfileFilter.All).first(),
        )
        assertEquals(
            listOf("USD"),
            repository.observeCurrencies(ProfileFilter.Selected("profile-usd")).first(),
        )
        assertTrue(
            repository.observeCurrencies(ProfileFilter.Selected("missing")).first().isEmpty(),
        )
    }

    @Test
    fun categoryTotalsUseNamesIconsAndAFallbackForMissingRows() = runBlocking {
        insert(category = Category.GROCERIES, amountMinor = 30_000L)
        insert(category = Category.DINING, amountMinor = 20_000L)
        insert(category = Category.DINING, amountMinor = 5_000L)
        insert(category = Category.SHOPPING, amountMinor = 10_000L)
        insert(
            category = Category.OTHER,
            amountMinor = 2_500L,
            categoryId = null,
        )

        val rows = repository.observeCategorySpend(
            profile = ProfileFilter.All,
            currency = "EGP",
            range = DashboardDateRange.ALL_TIME,
        ).first()

        assertEquals(4, rows.size)
        assertEquals(
            listOf("Groceries", "Dining", "Shopping", null),
            rows.map { it.name },
        )
        assertEquals(listOf(30_000L, 25_000L, 10_000L, 2_500L), rows.map { it.spendMinor })
        assertEquals(listOf(1, 2, 1, 1), rows.map { it.count })

        val groceries = rows.first { it.categoryId == SeedData.categoryId(Category.GROCERIES) }
        assertEquals(SeedData.DEFAULT_CATEGORY_ICON, groceries.icon)
        assertEquals(SeedData.DEFAULT_CATEGORY_COLOR, groceries.color)

        val shares = DashboardCategories.withShares(rows, totalSpendMinor = 67_500L)
        assertEquals(DashboardCategories.UNCATEGORIZED_NAME, shares.last().name)
        assertEquals("Groceries", shares.first().name)
    }

    @Test
    fun budgetSummaryUsesTheCurrentCycleAndD8Spend() = runBlocking {
        createBudget(
            category = Category.GROCERIES,
            amountMinor = 100_000L,
            type = BudgetPeriodType.MONTHLY,
        )
        createBudget(
            category = Category.DINING,
            amountMinor = 100_000L,
            type = BudgetPeriodType.MONTHLY,
        )
        createBudget(
            category = Category.SHOPPING,
            amountMinor = 50_000L,
            type = BudgetPeriodType.MONTHLY,
        )
        createBudget(
            category = Category.TRANSPORT,
            amountMinor = 50_000L,
            type = BudgetPeriodType.FIXED,
            start = LocalDate.of(2026, 11, 1),
            end = LocalDate.of(2026, 11, 10),
        )
        createBudget(
            category = Category.HEALTH,
            amountMinor = 20_000L,
            type = BudgetPeriodType.FIXED,
            start = LocalDate.of(2026, 12, 1),
            end = LocalDate.of(2026, 12, 31),
        )

        insert(category = Category.GROCERIES, amountMinor = 90_000L, on = LocalDate.of(2026, 11, 10))
        insert(category = Category.DINING, amountMinor = 120_000L, on = LocalDate.of(2026, 11, 11))
        insert(category = Category.SHOPPING, amountMinor = 1_000L, on = LocalDate.of(2026, 11, 12))
        insert(category = Category.TRANSPORT, amountMinor = 40_000L, on = LocalDate.of(2026, 11, 5))
        // A transfer linked to the groceries category is excluded from its D8 spend.
        insert(
            category = Category.TRANSFER,
            amountMinor = 999_000L,
            categoryId = SeedData.categoryId(Category.GROCERIES),
            on = LocalDate.of(2026, 11, 6),
        )

        val summary = repository.observeBudgetSummary("EGP") { today }.first()

        assertEquals(5, summary.rows.size)
        assertEquals(1, summary.onTrackCount)
        assertEquals(1, summary.nearLimitCount)
        assertEquals(1, summary.exceededCount)
        assertEquals(1, summary.endedCount)
        assertEquals(1, summary.upcomingCount)
        assertEquals(250_000L, summary.totalLimitMinor)
        assertEquals(211_000L, summary.totalSpentMinor)
        assertEquals(
            BudgetStanding.ENDED,
            summary.rows.last().standing,
        )
        assertEquals("Transport", summary.rows.last().categoryName)
        assertEquals(
            "Health",
            summary.rows.first { it.categoryId == SeedData.categoryId(Category.HEALTH) }
                .categoryName,
        )
    }

    private suspend fun insert(
        category: Category,
        amountMinor: Long,
        direction: Direction = Direction.DEBIT,
        currency: String = "EGP",
        profileId: String? = null,
        categoryId: String? = SeedData.categoryId(category),
        occurredAt: Instant = Instant.parse("2026-11-25T09:02:00Z"),
        occurredOn: LocalDate = LocalDate.of(2026, 11, 25),
        on: LocalDate? = null,
    ) {
        val day = on ?: occurredOn
        val instant = on?.let { day.atStartOfDay(java.time.ZoneOffset.UTC).toInstant() }
            ?: occurredAt
        database.transactionDao().insert(
            testTransaction(
                id = UUID.randomUUID(),
                category = category,
                categoryId = categoryId,
                amountMinor = amountMinor,
            ).copy(
                direction = direction,
                currency = currency,
                profileId = profileId,
                occurredAt = instant,
                occurredOn = day,
                occurredTime = java.time.LocalTime.of(9, 0),
            ),
        )
    }

    private suspend fun createBudget(
        category: Category,
        amountMinor: Long,
        type: BudgetPeriodType,
        start: LocalDate = LocalDate.of(2026, 11, 1),
        end: LocalDate? = null,
    ) {
        budgetRepository.create(
            Budget(
                id = UUID.randomUUID().toString(),
                categoryId = SeedData.categoryId(category),
                amountMinor = amountMinor,
                currency = "EGP",
                periodType = type,
                intervalDays = null,
                startDate = start,
                endDate = end,
                thresholdPercent = 80,
                createdAt = TEST_NOW,
                updatedAt = TEST_NOW,
            ),
        )
    }
}
