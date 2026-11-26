package com.expensetracker.data.repository

import com.expensetracker.data.local.DashboardDao
import com.expensetracker.domain.budget.BudgetPeriods
import com.expensetracker.domain.dashboard.DashboardBudgetSummaries
import com.expensetracker.domain.dashboard.DashboardBudgetSummary
import com.expensetracker.domain.dashboard.DashboardCategoryTotal
import com.expensetracker.domain.dashboard.DashboardDataBounds
import com.expensetracker.domain.dashboard.DashboardDateRange
import com.expensetracker.domain.dashboard.DashboardDaySpend
import com.expensetracker.domain.dashboard.DashboardTotals
import com.expensetracker.domain.model.Category
import com.expensetracker.domain.model.Profile
import com.expensetracker.domain.model.ProfileFilter
import java.time.LocalDate
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map

/**
 * Read seam for the dashboard. Every method is live (Room or a combined
 * revision flow), so a transaction insert or correction refreshes the screen
 * without polling. No writer lives here.
 */
interface DashboardRepository {

    /** Live wallets for the profile picker. Unassigned is supplied by the UI. */
    fun observeProfiles(): Flow<List<Profile>>

    /** Currencies that have rows in [profile], independent of the date range. */
    fun observeCurrencies(profile: ProfileFilter): Flow<List<String>>

    /** D8 totals for one currency and profile slice. */
    fun observeTotals(
        profile: ProfileFilter,
        currency: String,
        range: DashboardDateRange,
    ): Flow<DashboardTotals>

    /** D8 spend and transaction count per category. */
    fun observeCategorySpend(
        profile: ProfileFilter,
        currency: String,
        range: DashboardDateRange,
    ): Flow<List<DashboardCategoryTotal>>

    /** D8 spend per Cairo day, ordered ascending. */
    fun observeDailySpend(
        profile: ProfileFilter,
        currency: String,
        range: DashboardDateRange,
    ): Flow<List<DashboardDaySpend>>

    /** Earliest/latest `occurredOn` for the slice, used by All-time labels. */
    fun observeDataBounds(
        profile: ProfileFilter,
        currency: String,
    ): Flow<DashboardDataBounds>

    /**
     * Current-cycle budget progress in [currency]. [today] is read on every
     * emission so the caller controls the clock (BillingClock in production,
     * a fixed date in tests). Spend comes from [BudgetSpendStore], the same D8
     * seam the Budgets tab uses.
     */
    fun observeBudgetSummary(
        currency: String,
        today: () -> LocalDate,
    ): Flow<DashboardBudgetSummary>
}

/**
 * Room-backed dashboard reads. The profile predicate is translated once here
 * into the DAO's `(profileId, unassignedOnly)` pair; date ranges become
 * half-open Cairo instants in [DashboardDateRange].
 */
class RoomDashboardRepository(
    private val dashboardDao: DashboardDao,
    private val profileRepository: ProfileRepository,
    private val budgetRepository: BudgetRepository,
    private val categoryRepository: CategoryRepository,
    private val spendStore: BudgetSpendStore,
) : DashboardRepository {

    override fun observeProfiles(): Flow<List<Profile>> = profileRepository.observeProfiles()

    override fun observeCurrencies(profile: ProfileFilter): Flow<List<String>> =
        dashboardDao.observeCurrencies(
            profileId = profile.profileIdOrNull(),
            unassignedOnly = profile.isUnassigned(),
        )

    override fun observeTotals(
        profile: ProfileFilter,
        currency: String,
        range: DashboardDateRange,
    ): Flow<DashboardTotals> =
        dashboardDao.observeTotals(
            profileId = profile.profileIdOrNull(),
            unassignedOnly = profile.isUnassigned(),
            currency = currency,
            fromInstant = range.startInstant,
            toExclusiveInstant = range.endExclusiveInstant,
            excludedCategory = Category.TRANSFER.name,
            excludedCategoryTwo = Category.CASH_WITHDRAWAL.name,
        ).map { row ->
            DashboardTotals(
                debitMinor = row.debitMinor,
                debitCount = row.debitCount,
                creditMinor = row.creditMinor,
            )
        }

    override fun observeCategorySpend(
        profile: ProfileFilter,
        currency: String,
        range: DashboardDateRange,
    ): Flow<List<DashboardCategoryTotal>> =
        dashboardDao.observeCategorySpend(
            profileId = profile.profileIdOrNull(),
            unassignedOnly = profile.isUnassigned(),
            currency = currency,
            fromInstant = range.startInstant,
            toExclusiveInstant = range.endExclusiveInstant,
            excludedCategory = Category.TRANSFER.name,
            excludedCategoryTwo = Category.CASH_WITHDRAWAL.name,
        ).map { rows ->
            rows.map { row ->
                DashboardCategoryTotal(
                    categoryId = row.categoryId,
                    name = row.categoryName,
                    icon = row.categoryIcon,
                    color = row.categoryColor,
                    spendMinor = row.spendMinor,
                    count = row.transactionCount,
                )
            }
        }

    override fun observeDailySpend(
        profile: ProfileFilter,
        currency: String,
        range: DashboardDateRange,
    ): Flow<List<DashboardDaySpend>> =
        dashboardDao.observeDailySpend(
            profileId = profile.profileIdOrNull(),
            unassignedOnly = profile.isUnassigned(),
            currency = currency,
            fromInstant = range.startInstant,
            toExclusiveInstant = range.endExclusiveInstant,
            excludedCategory = Category.TRANSFER.name,
            excludedCategoryTwo = Category.CASH_WITHDRAWAL.name,
        ).map { rows ->
            rows.map { row ->
                DashboardDaySpend(
                    day = row.day,
                    spendMinor = row.spendMinor,
                    count = row.transactionCount,
                )
            }
        }

    override fun observeDataBounds(
        profile: ProfileFilter,
        currency: String,
    ): Flow<DashboardDataBounds> =
        dashboardDao.observeDataBounds(
            profileId = profile.profileIdOrNull(),
            unassignedOnly = profile.isUnassigned(),
            currency = currency,
            excludedCategory = Category.TRANSFER.name,
            excludedCategoryTwo = Category.CASH_WITHDRAWAL.name,
        ).map { row ->
            DashboardDataBounds(
                earliestDay = row.earliestDay,
                latestDay = row.latestDay,
            )
        }

    override fun observeBudgetSummary(
        currency: String,
        today: () -> LocalDate,
    ): Flow<DashboardBudgetSummary> =
        combine(
            budgetRepository.observeBudgets(),
            categoryRepository.observeCategories(),
            spendStore.observeSpendRevision(),
        ) { budgets, categories, _ ->
            val current = today()
            val selected = budgets.filter { it.currency.equals(currency, ignoreCase = true) }
            val spendByCategoryId = mutableMapOf<String, Long>()
            selected.forEach { budget ->
                val period = BudgetPeriods.periodFor(budget, current)
                spendByCategoryId[budget.categoryId] = if (period == null) {
                    0L
                } else {
                    spendStore.spend(
                        categoryId = budget.categoryId,
                        fromInstant = period.startInstant,
                        toExclusiveInstant = period.endExclusiveInstant,
                    ).debitMinor
                }
            }
            DashboardBudgetSummaries.build(
                currency = currency,
                budgets = selected,
                categoryNames = categories.associate { it.id to it.name },
                spendByCategoryId = spendByCategoryId,
                today = current,
            )
        }
}

/** The DAO pair only understands "one profile" or "unassigned"; All is null/false. */
private fun ProfileFilter.profileIdOrNull(): String? = when (this) {
    ProfileFilter.All, ProfileFilter.Unassigned -> null
    is ProfileFilter.Selected -> profileId
}

private fun ProfileFilter.isUnassigned(): Boolean = this == ProfileFilter.Unassigned
