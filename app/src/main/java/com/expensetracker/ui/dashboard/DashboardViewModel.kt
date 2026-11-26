package com.expensetracker.ui.dashboard

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.expensetracker.data.repository.DashboardRepository
import com.expensetracker.di.IoDispatcher
import com.expensetracker.domain.billing.BillingClock
import com.expensetracker.domain.dashboard.DashboardBudgetSummary
import com.expensetracker.domain.dashboard.DashboardCategories
import com.expensetracker.domain.dashboard.DashboardCategoryShare
import com.expensetracker.domain.dashboard.DashboardDataBounds
import com.expensetracker.domain.dashboard.DashboardDateRange
import com.expensetracker.domain.dashboard.DashboardRangePreset
import com.expensetracker.domain.dashboard.DashboardRanges
import com.expensetracker.domain.dashboard.DashboardTotals
import com.expensetracker.domain.dashboard.DashboardTrend
import com.expensetracker.domain.dashboard.DashboardTrends
import com.expensetracker.domain.model.ProfileFilter
import dagger.hilt.android.lifecycle.HiltViewModel
import java.time.LocalDate
import java.util.Locale
import javax.inject.Inject
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * Dashboard data and filters.
 *
 * Every emission combines four live Room reads (totals, category spend, daily
 * spend, data bounds) with the budget summary, which itself observes the
 * transaction revision. `flatMapLatest` restarts the queries when the filter
 * changes, so a stale window can never overwrite a newer one.
 *
 * [BillingClock] supplies "today" for preset resolution and budget cycles; the
 * clock is injected so tests pin month/year/leap boundaries.
 */
@HiltViewModel
class DashboardViewModel @Inject constructor(
    private val repository: DashboardRepository,
    private val billingClock: BillingClock,
    @IoDispatcher private val ioDispatcher: CoroutineDispatcher,
) : ViewModel() {

    private data class Content(
        val filter: DashboardFilter,
        val totals: DashboardTotals,
        val categories: List<DashboardCategoryShare>,
        val topCategories: List<DashboardCategoryShare>,
        val trend: DashboardTrend,
        val budgetSummary: DashboardBudgetSummary,
        val dataBounds: DashboardDataBounds,
        val range: DashboardDateRange,
        val today: LocalDate,
    )

    private sealed interface DataEvent {
        data class Ready(val content: Content) : DataEvent
        data object Failed : DataEvent
    }

    private val initialToday: LocalDate = billingClock.today()

    private val _uiState = MutableStateFlow(
        DashboardUiState(
            loading = true,
            filter = DashboardFilter(),
            range = DashboardRanges.resolve(
                preset = DashboardRangePreset.THIS_MONTH,
                today = initialToday,
            ),
            today = initialToday,
        ),
    )
    val uiState: StateFlow<DashboardUiState> = _uiState.asStateFlow()

    private val filter = MutableStateFlow(DashboardFilter())
    private val retrySignal = MutableStateFlow(0L)

    init {
        observeData()
        observeCurrencies()
        observeProfiles()
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    private fun observeData() {
        viewModelScope.launch {
            combine(filter, retrySignal) { current, _ -> current }
                .flatMapLatest { current -> contentFlow(current) }
                .flowOn(ioDispatcher)
                .collect { event ->
                    when (event) {
                        is DataEvent.Ready -> publish(event.content)
                        DataEvent.Failed -> _uiState.update {
                            it.copy(
                                loading = false,
                                error = DashboardUiState.LOAD_ERROR,
                            )
                        }
                    }
                }
        }
    }

    private fun contentFlow(current: DashboardFilter): Flow<DataEvent> {
        val today = billingClock.today()
        val range = DashboardRanges.resolve(
            preset = current.rangePreset,
            today = today,
            custom = current.customRange,
        )
        return combine(
            repository.observeTotals(current.profile, current.currency, range),
            repository.observeCategorySpend(current.profile, current.currency, range),
            repository.observeDailySpend(current.profile, current.currency, range),
            repository.observeDataBounds(current.profile, current.currency),
            repository.observeBudgetSummary(current.currency, billingClock::today),
        ) { totals, categories, daily, bounds, budgets ->
            val effectiveRange = DashboardRanges.withBounds(
                range = range,
                earliestDay = bounds.earliestDay,
                latestDay = bounds.latestDay,
            )
            val shares = DashboardCategories.withShares(
                totals = categories,
                totalSpendMinor = totals.debitMinor,
            )
            Content(
                filter = current,
                totals = totals,
                categories = shares,
                topCategories = DashboardCategories.top(shares),
                trend = DashboardTrends.build(
                    range = effectiveRange,
                    dailySpend = daily.associate { it.day to it.spendMinor },
                ),
                budgetSummary = budgets,
                dataBounds = bounds,
                range = effectiveRange,
                today = today,
            )
        }.map<Content, DataEvent> { DataEvent.Ready(it) }
            // Keep the outer filter subscription alive: a failed query emits one
            // error event, and retry()/a filter change starts a fresh one.
            .catch { emit(DataEvent.Failed) }
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    private fun observeCurrencies() {
        viewModelScope.launch {
            filter
                .map { it.profile }
                .distinctUntilChanged()
                .flatMapLatest { profile ->
                    repository.observeCurrencies(profile)
                        .catch { emit(emptyList()) }
                }
                .flowOn(ioDispatcher)
                .collect { currencies ->
                    val normalized = currencies
                        .map { it.trim().uppercase(Locale.ROOT) }
                        .filter { it.isNotEmpty() }
                        .distinct()
                        .sorted()
                    _uiState.update { it.copy(availableCurrencies = normalized) }
                    ensureSelectedCurrency(normalized)
                }
        }
    }

    private fun observeProfiles() {
        viewModelScope.launch {
            repository.observeProfiles()
                .catch { emit(emptyList()) }
                .flowOn(ioDispatcher)
                .collect { profiles ->
                    _uiState.update { it.copy(profiles = profiles) }
                    val selected = filter.value.profile
                    if (selected is ProfileFilter.Selected &&
                        profiles.none { it.id == selected.profileId }
                    ) {
                        setProfile(ProfileFilter.All)
                    }
                }
        }
    }

    fun setRangePreset(preset: DashboardRangePreset) {
        applyFilter(filter.value.copy(rangePreset = preset))
    }

    /** Applies a custom range and switches the preset to Custom in one step. */
    fun setCustomRange(from: LocalDate?, toInclusive: LocalDate?) {
        applyFilter(
            filter.value.copy(
                rangePreset = DashboardRangePreset.CUSTOM,
                customRange = DashboardRanges.normalize(from, toInclusive),
            ),
        )
    }

    fun setProfile(profile: ProfileFilter) {
        applyFilter(filter.value.copy(profile = profile))
    }

    fun setCurrency(currency: String) {
        val normalized = DashboardFilter.normalizeCurrency(currency)
        if (normalized.isEmpty()) return
        applyFilter(filter.value.copy(currency = normalized))
    }

    /** Restores This month + All profiles + the default currency, clearing a custom range. */
    fun clearFilters() {
        val defaultCurrency = DashboardFilter.defaultCurrency(
            _uiState.value.availableCurrencies,
        )
        applyFilter(DashboardFilter(currency = defaultCurrency))
    }

    /** Re-subscribes the live queries after a read failure. */
    fun retry() {
        _uiState.update { it.copy(loading = true, error = null) }
        retrySignal.update { it + 1L }
    }

    private fun ensureSelectedCurrency(available: List<String>) {
        if (available.isEmpty()) return
        val current = filter.value.currency
        val target = when {
            available.any { it.equals(current, ignoreCase = true) } -> current
            available.any {
                it.equals(DashboardFilter.DEFAULT_CURRENCY, ignoreCase = true)
            } -> DashboardFilter.DEFAULT_CURRENCY
            else -> available.first()
        }
        if (!target.equals(current, ignoreCase = true)) {
            setCurrency(target)
        }
    }

    /**
     * Publishes the filter synchronously before restarting the queries, so the
     * chip row never renders a click behind the loaded data.
     */
    private fun applyFilter(newFilter: DashboardFilter) {
        if (newFilter == filter.value) return
        _uiState.update { it.copy(filter = newFilter, loading = true, error = null) }
        filter.value = newFilter
    }

    private fun publish(content: Content) {
        // A cancelled inner flow can still deliver one last value; never let it
        // overwrite the state for a newer filter.
        if (content.filter != filter.value) return
        _uiState.update {
            it.copy(
                loading = false,
                error = null,
                totals = content.totals,
                categories = content.categories,
                topCategories = content.topCategories,
                trend = content.trend,
                budgetSummary = content.budgetSummary,
                dataBounds = content.dataBounds,
                range = content.range,
                today = content.today,
            )
        }
    }
}
