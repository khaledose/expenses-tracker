package com.expensetracker.ui.dashboard

import com.expensetracker.data.repository.DashboardRepository
import com.expensetracker.domain.billing.BillingClock
import com.expensetracker.domain.dashboard.DashboardBudgetSummary
import com.expensetracker.domain.dashboard.DashboardCategoryShare
import com.expensetracker.domain.dashboard.DashboardCategoryTotal
import com.expensetracker.domain.dashboard.DashboardDataBounds
import com.expensetracker.domain.dashboard.DashboardDateRange
import com.expensetracker.domain.dashboard.DashboardDaySpend
import com.expensetracker.domain.dashboard.DashboardRangePreset
import com.expensetracker.domain.dashboard.DashboardTotals
import com.expensetracker.domain.model.Profile
import com.expensetracker.domain.model.ProfileFilter
import com.expensetracker.domain.model.ProfileType
import com.expensetracker.testing.MainDispatcherRule
import java.time.Instant
import java.time.LocalDate
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class DashboardViewModelTest {

    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    private val today: LocalDate = LocalDate.of(2026, 11, 25)
    private val repository = FakeDashboardRepository()

    @Test
    fun initialStateIsLoadingForThisMonth() {
        val viewModel = viewModel()

        val state = viewModel.uiState.value
        assertTrue(state.loading)
        assertNull(state.error)
        assertEquals(DashboardRangePreset.THIS_MONTH, state.filter.rangePreset)
        assertEquals(LocalDate.of(2026, 11, 1), state.range.from)
        assertEquals(today, state.range.toInclusive)
        assertEquals(today, state.today)
    }

    @Test
    fun liveDataProducesTotalsCategoriesTrendAndBudgets() = runTest(
        mainDispatcherRule.testDispatcher.scheduler,
    ) {
        repository.totals = DashboardTotals(
            debitMinor = 25_000L,
            debitCount = 3,
            creditMinor = 100_000L,
        )
        repository.categories = listOf(
            total("groceries", "Groceries", 20_000L, 2),
            total("dining", "Dining", 5_000L, 1),
        )
        repository.daily = listOf(
            DashboardDaySpend(LocalDate.of(2026, 11, 24), 20_000L, 2),
            DashboardDaySpend(LocalDate.of(2026, 11, 25), 5_000L, 1),
        )
        repository.bounds = DashboardDataBounds(
            earliestDay = LocalDate.of(2026, 1, 5),
            latestDay = today,
        )
        val budgetSummary = DashboardBudgetSummary(
            currency = "EGP",
            rows = emptyList(),
            totalLimitMinor = 0L,
            totalSpentMinor = 0L,
        )
        repository.budget = budgetSummary

        val viewModel = viewModel()
        advanceUntilIdle()

        val state = viewModel.uiState.value
        assertFalse(state.loading)
        assertNull(state.error)
        assertFalse(state.isEmpty)
        assertEquals(25_000L, state.totals.debitMinor)
        assertEquals(3, state.totals.debitCount)
        assertEquals(100_000L, state.totals.creditMinor)
        assertEquals(listOf("Groceries", "Dining"), state.categories.map { it.name })
        assertEquals(0.8f, state.categories.first().share, 0.0001f)
        assertEquals(listOf("Groceries", "Dining"), state.topCategories.map { it.name })
        assertEquals(budgetSummary, state.budgetSummary)

        // The preset range is 1-25 Nov, which is 25 daily buckets.
        assertEquals(25, state.trend.buckets.size)
        assertEquals(20_000L, state.trend.buckets.first { it.start.dayOfMonth == 24 }.spendMinor)
        assertEquals(20_000L, state.trend.maxSpendMinor)
        assertEquals(LocalDate.of(2026, 11, 1), state.range.from)
    }

    @Test
    fun emptyPeriodIsNotAnError() = runTest(mainDispatcherRule.testDispatcher.scheduler) {
        repository.totals = DashboardTotals.EMPTY
        repository.bounds = DashboardDataBounds.EMPTY

        val viewModel = viewModel()
        advanceUntilIdle()

        val state = viewModel.uiState.value
        assertFalse(state.loading)
        assertNull(state.error)
        assertTrue(state.isEmpty)
        assertFalse(state.hasAnyData)
        assertTrue(state.trend.isEmpty)
    }

    @Test
    fun rangePresetsResolveAgainstTheInjectedClock() = runTest(
        mainDispatcherRule.testDispatcher.scheduler,
    ) {
        repository.bounds = DashboardDataBounds(
            earliestDay = LocalDate.of(2026, 1, 5),
            latestDay = today,
        )
        val viewModel = viewModel()
        advanceUntilIdle()

        viewModel.setRangePreset(DashboardRangePreset.LAST_MONTH)
        advanceUntilIdle()

        var state = viewModel.uiState.value
        assertEquals(DashboardRangePreset.LAST_MONTH, state.filter.rangePreset)
        assertEquals(LocalDate.of(2026, 10, 1), state.range.from)
        assertEquals(LocalDate.of(2026, 10, 31), state.range.toInclusive)
        assertEquals(LocalDate.of(2026, 10, 1), repository.lastTotalsQuery?.range?.from)

        viewModel.setRangePreset(DashboardRangePreset.ALL_TIME)
        advanceUntilIdle()

        state = viewModel.uiState.value
        assertEquals(DashboardRangePreset.ALL_TIME, state.filter.rangePreset)
        // All-time is filled from the live data bounds for labels and buckets.
        assertEquals(LocalDate.of(2026, 1, 5), state.range.from)
        assertEquals(today, state.range.toInclusive)
    }

    @Test
    fun customRangeIsNormalizedAndSwitchesToCustom() = runTest(
        mainDispatcherRule.testDispatcher.scheduler,
    ) {
        val viewModel = viewModel()
        advanceUntilIdle()

        viewModel.setCustomRange(
            from = LocalDate.of(2026, 11, 20),
            toInclusive = LocalDate.of(2026, 11, 10),
        )
        advanceUntilIdle()

        val state = viewModel.uiState.value
        assertEquals(DashboardRangePreset.CUSTOM, state.filter.rangePreset)
        assertEquals(LocalDate.of(2026, 11, 10), state.filter.customRange.from)
        assertEquals(LocalDate.of(2026, 11, 20), state.filter.customRange.toInclusive)
        assertEquals(LocalDate.of(2026, 11, 10), state.range.from)
        assertEquals(LocalDate.of(2026, 11, 20), state.range.toInclusive)
        assertTrue(state.hasActiveFilters)
    }

    @Test
    fun profileAndCurrencyChangesRequeryAndClearRestoresDefaults() = runTest(
        mainDispatcherRule.testDispatcher.scheduler,
    ) {
        repository.currencies = MutableStateFlow(listOf("EGP", "USD"))
        val viewModel = viewModel()
        advanceUntilIdle()

        viewModel.setProfile(ProfileFilter.Unassigned)
        advanceUntilIdle()
        assertEquals(ProfileFilter.Unassigned, repository.lastTotalsQuery?.profile)
        assertTrue(viewModel.uiState.value.hasActiveFilters)

        viewModel.setCurrency("USD")
        advanceUntilIdle()
        assertEquals("USD", repository.lastTotalsQuery?.currency)
        assertEquals("USD", viewModel.uiState.value.filter.currency)

        viewModel.clearFilters()
        advanceUntilIdle()

        val state = viewModel.uiState.value
        assertEquals(DashboardFilter(), state.filter)
        assertEquals(ProfileFilter.All, repository.lastTotalsQuery?.profile)
        assertEquals("EGP", repository.lastTotalsQuery?.currency)
        assertFalse(state.hasActiveFilters)
    }

    @Test
    fun currencyDefaultsToEgpWhenPresentOtherwiseTheFirst() = runTest(
        mainDispatcherRule.testDispatcher.scheduler,
    ) {
        repository.currencies = MutableStateFlow(listOf("USD", "EGP"))
        val egpFirst = viewModel()
        advanceUntilIdle()

        assertEquals("EGP", egpFirst.uiState.value.filter.currency)

        repository.currencies = MutableStateFlow(listOf("USD", "EUR"))
        val noEgp = viewModel()
        advanceUntilIdle()

        assertEquals("EUR", noEgp.uiState.value.filter.currency)
        assertEquals("EUR", noEgp.uiState.value.defaultCurrency)
        assertFalse(noEgp.uiState.value.hasActiveFilters)
    }

    @Test
    fun selectedProfileThatDisappearsFallsBackToAllProfiles() = runTest(
        mainDispatcherRule.testDispatcher.scheduler,
    ) {
        repository.profiles.value = listOf(profile("profile-1"))
        val viewModel = viewModel()
        advanceUntilIdle()

        viewModel.setProfile(ProfileFilter.Selected("profile-1"))
        advanceUntilIdle()
        assertEquals(ProfileFilter.Selected("profile-1"), viewModel.uiState.value.filter.profile)

        repository.profiles.value = emptyList()
        advanceUntilIdle()

        assertEquals(ProfileFilter.All, viewModel.uiState.value.filter.profile)
    }

    @Test
    fun readFailureBecomesAnErrorAndRetryRecovers() = runTest(
        mainDispatcherRule.testDispatcher.scheduler,
    ) {
        repository.failure = IllegalStateException("boom")
        val viewModel = viewModel()
        advanceUntilIdle()

        var state = viewModel.uiState.value
        assertFalse(state.loading)
        assertEquals(DashboardUiState.LOAD_ERROR, state.error)
        assertFalse(state.isEmpty)

        repository.failure = null
        viewModel.retry()
        advanceUntilIdle()

        state = viewModel.uiState.value
        assertFalse(state.loading)
        assertNull(state.error)
    }

    @Test
    fun topCategoriesStopAtFive() = runTest(mainDispatcherRule.testDispatcher.scheduler) {
        repository.totals = DashboardTotals(60_000L, 6, 0L)
        repository.categories = (1..6).map { index ->
            total("category-$index", "Category $index", index * 10_000L, 1)
        }

        val viewModel = viewModel()
        advanceUntilIdle()

        assertEquals(6, viewModel.uiState.value.categories.size)
        assertEquals(5, viewModel.uiState.value.topCategories.size)
        assertEquals("Category 6", viewModel.uiState.value.topCategories.first().name)
    }

    private fun viewModel(): DashboardViewModel = DashboardViewModel(
        repository = repository,
        billingClock = BillingClock { today },
        ioDispatcher = mainDispatcherRule.testDispatcher,
    )

    private fun total(
        categoryId: String,
        name: String,
        spendMinor: Long,
        count: Int,
    ): DashboardCategoryTotal = DashboardCategoryTotal(
        categoryId = categoryId,
        name = name,
        icon = "category",
        color = "#006B57",
        spendMinor = spendMinor,
        count = count,
    )

    private fun profile(id: String): Profile = Profile(
        id = id,
        groupId = "group-1",
        type = ProfileType.DEBIT,
        name = "Wallet $id",
        bankId = "CIB",
        last4 = "1234",
        billingStartDay = null,
        billingCycleDays = null,
        autoCreated = false,
        needsSetup = false,
        createdAt = Instant.parse("2026-01-01T00:00:00Z"),
        updatedAt = Instant.parse("2026-01-01T00:00:00Z"),
    )

    private data class TotalsQuery(
        val profile: ProfileFilter,
        val currency: String,
        val range: DashboardDateRange,
    )

    private class FakeDashboardRepository : DashboardRepository {

        val profiles = MutableStateFlow<List<Profile>>(emptyList())
        var currencies = MutableStateFlow<List<String>>(emptyList())
        var totals: DashboardTotals = DashboardTotals.EMPTY
        var categories: List<DashboardCategoryTotal> = emptyList()
        var daily: List<DashboardDaySpend> = emptyList()
        var bounds: DashboardDataBounds = DashboardDataBounds.EMPTY
        var budget: DashboardBudgetSummary = DashboardBudgetSummary.EMPTY
        var failure: Throwable? = null

        var lastTotalsQuery: TotalsQuery? = null
        val totalsQueries = mutableListOf<TotalsQuery>()
        val budgetCurrencies = mutableListOf<String>()

        override fun observeProfiles(): Flow<List<Profile>> = profiles

        override fun observeCurrencies(profile: ProfileFilter): Flow<List<String>> = currencies

        override fun observeTotals(
            profile: ProfileFilter,
            currency: String,
            range: DashboardDateRange,
        ): Flow<DashboardTotals> = flow {
            val query = TotalsQuery(profile, currency, range)
            totalsQueries += query
            lastTotalsQuery = query
            failure?.let { throw it }
            emit(totals)
        }

        override fun observeCategorySpend(
            profile: ProfileFilter,
            currency: String,
            range: DashboardDateRange,
        ): Flow<List<DashboardCategoryTotal>> = flowOf(categories)

        override fun observeDailySpend(
            profile: ProfileFilter,
            currency: String,
            range: DashboardDateRange,
        ): Flow<List<DashboardDaySpend>> = flowOf(daily)

        override fun observeDataBounds(
            profile: ProfileFilter,
            currency: String,
        ): Flow<DashboardDataBounds> = flowOf(bounds)

        override fun observeBudgetSummary(
            currency: String,
            today: () -> LocalDate,
        ): Flow<DashboardBudgetSummary> = flow {
            budgetCurrencies += currency
            emit(budget.copy(currency = currency))
        }
    }
}
