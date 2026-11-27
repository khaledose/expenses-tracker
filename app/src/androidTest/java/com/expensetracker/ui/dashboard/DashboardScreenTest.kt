package com.expensetracker.ui.dashboard

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.expensetracker.domain.budget.BudgetProgress
import com.expensetracker.domain.budget.BudgetStanding
import com.expensetracker.domain.dashboard.DashboardBudgetRow
import com.expensetracker.domain.dashboard.DashboardBudgetSummary
import com.expensetracker.domain.dashboard.DashboardCategoryShare
import com.expensetracker.domain.dashboard.DashboardDataBounds
import com.expensetracker.domain.dashboard.DashboardDateRange
import com.expensetracker.domain.dashboard.DashboardRangePreset
import com.expensetracker.domain.dashboard.DashboardTotals
import com.expensetracker.domain.dashboard.DashboardTrend
import com.expensetracker.domain.dashboard.DashboardTrendBucket
import com.expensetracker.domain.dashboard.DashboardTrendGranularity
import com.expensetracker.domain.model.Budget
import com.expensetracker.domain.model.BudgetPeriodType
import com.expensetracker.domain.model.Profile
import com.expensetracker.domain.model.ProfileFilter
import com.expensetracker.domain.model.ProfileType
import com.expensetracker.ui.theme.ExpensesTrackerTheme
import java.time.Instant
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * State-driven Compose coverage for the Dashboard. The real ViewModel and Room
 * are covered by T05; here the content receives every state the screen can
 * render, plus recording actions for chips, the sheet, retry, and budget tap.
 */
@RunWith(AndroidJUnit4::class)
class DashboardScreenTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private val today = LocalDate.of(2026, 11, 26)
    private val range = DashboardDateRange(LocalDate.of(2026, 11, 1), today)

    private val profiles = listOf(
        profile("p1", "CIB Visa", ProfileType.CREDIT),
        profile("p2", "Cash", ProfileType.CASH),
    )

    private val categories = listOf(
        category("c1", "Groceries", 50_000, 6, 0.4051f),
        category("c2", "Dining", 30_000, 3, 0.2430f),
        category("c3", "Transport", 20_000, 2, 0.1620f),
        category("c4", "Health", 10_000, 1, 0.0810f),
        category("c5", "Shopping", 8_000, 1, 0.0648f),
        category("c6", "Subscriptions", 5_450, 1, 0.0441f),
    )

    private fun baseState(
        loading: Boolean = false,
        error: String? = null,
        filter: DashboardFilter = DashboardFilter(),
        totals: DashboardTotals = DashboardTotals(
            debitMinor = 123_450,
            debitCount = 12,
            creditMinor = 500_000,
        ),
        trend: DashboardTrend = trend(),
        dataBounds: DashboardDataBounds = DashboardDataBounds(
            earliestDay = LocalDate.of(2026, 1, 1),
            latestDay = today,
        ),
        budgetSummary: DashboardBudgetSummary = budgetSummary(),
    ) = DashboardUiState(
        loading = loading,
        error = error,
        filter = filter,
        range = range,
        today = today,
        profiles = profiles,
        availableCurrencies = listOf("EGP", "USD"),
        totals = totals,
        categories = if (totals.debitCount > 0) categories else emptyList(),
        topCategories = if (totals.debitCount > 0) categories.take(5) else emptyList(),
        trend = if (totals.debitCount > 0) trend else DashboardTrend.EMPTY,
        budgetSummary = budgetSummary,
        dataBounds = dataBounds,
    )

    private fun setContent(
        state: DashboardUiState,
        onOpenBudgets: () -> Unit = {},
        actions: DashboardActions = DashboardActions(),
    ) {
        composeRule.setContent {
            ExpensesTrackerTheme {
                DashboardContent(
                    state = state,
                    actions = actions,
                    onOpenBudgets = onOpenBudgets,
                )
            }
        }
    }

    private fun scrollTo(tag: String) {
        composeRule.onNodeWithTag("dashboard_list")
            .performScrollToNode(hasTestTag(tag))
    }

    @Test
    fun summaryShowsSpendFullDatesDebitCountAndIncomeSeparately() {
        setContent(baseState())

        composeRule.onNodeWithTag("dashboard_total_spend")
            .assertTextContains("EGP 1,234.50")
        composeRule.onNodeWithTag("dashboard_period")
            .assertTextContains("1 Nov 2026 – 26 Nov 2026")
        composeRule.onNodeWithTag("dashboard_debit_count")
            .assertTextContains("12 debit transactions")
        composeRule.onNodeWithTag("dashboard_income")
            .assertTextContains("EGP 5,000.00")
        composeRule.onNodeWithTag("dashboard_d8_note")
            .assertTextContains("Debits only · transfers and cash withdrawals are excluded")
        composeRule.onNodeWithText("Credits, never subtracted from spend")
            .assertIsDisplayed()
    }

    @Test
    fun budgetBandShowsCountsTotalsAndOpensBudgets() {
        var opened = false
        setContent(baseState(), onOpenBudgets = { opened = true })

        scrollTo("dashboard_budget_band")
        composeRule.onNodeWithTag("dashboard_budget_band").assertIsDisplayed()
        composeRule.onNodeWithTag("dashboard_budget_on_track")
            .assertTextContains("2", substring = true)
        composeRule.onNodeWithTag("dashboard_budget_near")
            .assertTextContains("1", substring = true)
        composeRule.onNodeWithTag("dashboard_budget_over")
            .assertTextContains("1", substring = true)
        composeRule.onNodeWithTag("dashboard_budget_totals", useUnmergedTree = true)
            .assertTextContains("EGP 3,800.00 spent of EGP 5,000.00")

        composeRule.onNodeWithTag("dashboard_budget_band").performClick()
        assertTrue(opened)
    }

    @Test
    fun budgetBandShowsQuietLineWhenTheCurrencyHasNoBudgets() {
        setContent(
            baseState(budgetSummary = DashboardBudgetSummary.EMPTY),
        )

        scrollTo("dashboard_budget_band")
        composeRule.onNodeWithTag("dashboard_budget_empty", useUnmergedTree = true)
            .assertTextContains(DashboardText.BUDGET_EMPTY)
        composeRule.onNodeWithTag("dashboard_budget_progress", useUnmergedTree = true)
            .assertDoesNotExist()
    }

    @Test
    fun activeFilterChipsRemovePredictablyAndFilterBadgeIsVisible() {
        var rangePreset: DashboardRangePreset? = null
        var profile: ProfileFilter? = null
        var currency: String? = null
        var cleared = false

        setContent(
            state = baseState(
                filter = DashboardFilter(
                    rangePreset = DashboardRangePreset.LAST_MONTH,
                    profile = ProfileFilter.Selected("p1"),
                    currency = "USD",
                ),
            ),
            actions = DashboardActions(
                onRangePreset = { rangePreset = it },
                onProfile = { profile = it },
                onCurrency = { currency = it },
                onClearFilters = { cleared = true },
            ),
        )

        composeRule.onNodeWithTag("dashboard_filter_badge", useUnmergedTree = true).assertExists()
        composeRule.onNodeWithTag("dashboard_filter_active_period")
            .assertTextContains("Last month")
        composeRule.onNodeWithTag("dashboard_filter_active_profile")
            .assertTextContains("CIB Visa")
        composeRule.onNodeWithTag("dashboard_filter_active_currency")
            .assertTextContains("USD")

        composeRule.onNodeWithTag("dashboard_filter_active_profile").performScrollTo().performClick()
        assertEquals(ProfileFilter.All, profile)

        composeRule.onNodeWithTag("dashboard_filter_active_currency").performScrollTo().performClick()
        assertEquals("EGP", currency)

        composeRule.onNodeWithTag("dashboard_filter_active_period").performScrollTo().performClick()
        assertEquals(DashboardRangePreset.THIS_MONTH, rangePreset)

        composeRule.onNodeWithTag("dashboard_clear_filters").performScrollTo().performClick()
        assertTrue(cleared)
    }

    @Test
    fun filterActionOpensTheSheet() {
        setContent(baseState())

        composeRule.onNodeWithTag("dashboard_filter").performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("dashboard_filter_sheet").assertIsDisplayed()
        composeRule.onNodeWithText(DashboardText.FILTER_TITLE).assertIsDisplayed()
    }

    @Test
    fun filterSheetOffersPresetsProfilesAndCurrenciesAndAppliesImmediately() {
        var rangePreset: DashboardRangePreset? = null
        var profile: ProfileFilter? = null
        var currency: String? = null
        var cleared = false
        var done = false

        composeRule.setContent {
            ExpensesTrackerTheme {
                DashboardFilterSheetContent(
                    state = baseState(
                        filter = DashboardFilter(
                            profile = ProfileFilter.Selected("p1"),
                        ),
                    ),
                    actions = DashboardActions(
                        onRangePreset = { rangePreset = it },
                        onProfile = { profile = it },
                        onCurrency = { currency = it },
                        onClearFilters = { cleared = true },
                    ),
                    onDone = { done = true },
                )
            }
        }

        composeRule.onNodeWithTag("dashboard_filter_range_this_month").assertIsDisplayed()
        composeRule.onNodeWithTag("dashboard_filter_range_last_month").performClick()
        assertEquals(DashboardRangePreset.LAST_MONTH, rangePreset)

        composeRule.onNodeWithTag("dashboard_filter_profile_all").performClick()
        assertEquals(ProfileFilter.All, profile)

        composeRule.onNodeWithTag("dashboard_filter_profile_unassigned").performClick()
        assertEquals(ProfileFilter.Unassigned, profile)

        composeRule.onNodeWithTag("dashboard_filter_profile_p1").performClick()
        assertEquals(ProfileFilter.Selected("p1"), profile)

        composeRule.onNodeWithTag("dashboard_filter_currency_usd")
            .performScrollTo()
            .performClick()
        assertEquals("USD", currency)

        composeRule.onNodeWithTag("dashboard_filter_clear")
            .performScrollTo()
            .performClick()
        assertTrue(cleared)

        composeRule.onNodeWithTag("dashboard_filter_done")
            .performScrollTo()
            .performClick()
        assertTrue(done)
    }

    @Test
    fun customRangeUsesAMaterialDatePickerAndAppliesDates() {
        var appliedFrom: LocalDate? = null
        var appliedTo: LocalDate? = null

        composeRule.setContent {
            ExpensesTrackerTheme {
                DashboardFilterSheetContent(
                    state = baseState(
                        filter = DashboardFilter(
                            customRange = DashboardDateRange(
                                LocalDate.of(2026, 10, 1),
                                LocalDate.of(2026, 10, 31),
                            ),
                        ),
                    ),
                    actions = DashboardActions(
                        onCustomRange = { from, to ->
                            appliedFrom = from
                            appliedTo = to
                        },
                    ),
                    onDone = {},
                )
            }
        }

        composeRule.onNodeWithTag("dashboard_filter_custom").performClick()
        composeRule.onNodeWithTag("dashboard_custom_apply").assertIsDisplayed()
        composeRule.onNodeWithTag("dashboard_custom_apply").performClick()

        assertEquals(LocalDate.of(2026, 10, 1), appliedFrom)
        assertEquals(LocalDate.of(2026, 10, 31), appliedTo)
    }

    @Test
    fun emptyRangeOffersShowAllTimeWhenSpendingExistsOutsideIt() {
        var showAllTime = false
        setContent(
            state = baseState(
                totals = DashboardTotals.EMPTY,
                trend = DashboardTrend.EMPTY,
            ),
            actions = DashboardActions(
                onRangePreset = { showAllTime = it == DashboardRangePreset.ALL_TIME },
            ),
        )

        scrollTo("dashboard_empty")
        composeRule.onNodeWithText(DashboardText.EMPTY_TITLE).assertIsDisplayed()
        composeRule.onNodeWithText(DashboardText.SHOW_ALL_TIME).performClick()
        assertTrue(showAllTime)
    }

    @Test
    fun creditsWithoutDebitsStayVisibleAboveTheEmptySpendMessage() {
        setContent(
            state = baseState(
                totals = DashboardTotals(
                    debitMinor = 0,
                    debitCount = 0,
                    creditMinor = 50_000,
                ),
                dataBounds = DashboardDataBounds.EMPTY,
                trend = DashboardTrend.EMPTY,
            ),
        )

        composeRule.onNodeWithTag("dashboard_total_spend")
            .assertTextContains("EGP 0.00")
        composeRule.onNodeWithTag("dashboard_income")
            .assertTextContains("EGP 500.00")

        scrollTo("dashboard_empty")
        composeRule.onNodeWithText(DashboardText.EMPTY_NO_DATA_TITLE)
            .assertIsDisplayed()
    }

    @Test
    fun loadingStateIsExplicit() {
        setContent(baseState(loading = true, totals = DashboardTotals.EMPTY))

        composeRule.onNodeWithTag("dashboard_loading").assertIsDisplayed()
    }

    @Test
    fun errorStateRetries() {
        var retried = false
        setContent(
            state = baseState(
                error = DashboardUiState.LOAD_ERROR,
                totals = DashboardTotals.EMPTY,
            ),
            actions = DashboardActions(onRetry = { retried = true }),
        )

        composeRule.onNodeWithTag("dashboard_error").assertIsDisplayed()
        composeRule.onNodeWithTag("dashboard_retry").performClick()
        assertTrue(retried)
    }

    @Test
    fun refreshingWithContentKeepsSummaryVisible() {
        setContent(baseState(loading = true))

        composeRule.onNodeWithTag("dashboard_refreshing").assertIsDisplayed()
        composeRule.onNodeWithTag("dashboard_total_spend")
            .assertTextContains("EGP 1,234.50")
    }

    @Test
    fun trendChartExposesTextSummaryAndAxisLabels() {
        setContent(baseState())

        scrollTo("dashboard_trend_chart")
        composeRule.onNodeWithTag("dashboard_trend_chart").assertIsDisplayed()
        composeRule.onNodeWithTag("dashboard_trend_summary")
            .assertTextContains("Peak 5 Nov 2026 at EGP 500.00", substring = true)
        composeRule.onNodeWithText("Peak 5 Nov 2026 · EGP 500.00")
            .assertIsDisplayed()
        composeRule.onNodeWithText("1 Nov 2026").assertExists()
        composeRule.onNodeWithText("26 Nov 2026").assertExists()

        val expected = DashboardText.trendSummary(trend(), "EGP")
        composeRule.onNodeWithTag("dashboard_trend_chart")
            .assertContentDescriptionEquals(expected)
    }

    @Test
    fun emptyTrendShowsAShortLineInsteadOfAnEmptyBox() {
        setContent(
            state = baseState(trend = DashboardTrend.EMPTY),
        )

        scrollTo("dashboard_trend_empty")
        composeRule.onNodeWithTag("dashboard_trend_empty")
            .assertTextContains(DashboardText.TREND_EMPTY)
    }

    @Test
    fun categoryBreakdownRepeatsNamesAmountsAndRankedRows() {
        setContent(baseState())

        scrollTo("dashboard_category_band")
        composeRule.onNodeWithTag("dashboard_category_band").assertIsDisplayed()
        composeRule.onNodeWithTag("dashboard_category_legend_name_c1")
            .assertTextContains("Groceries")
        composeRule.onNodeWithTag("dashboard_category_legend_amount_c1")
            .assertTextContains("EGP 500.00")
        composeRule.onNodeWithTag("dashboard_category_legend_name_band_other")
            .assertTextContains(DashboardText.OTHER)

        scrollTo("dashboard_top_category_c1")
        composeRule.onNodeWithTag("dashboard_top_category_name_c1")
            .assertTextContains("Groceries")
        composeRule.onNodeWithTag("dashboard_top_category_amount_c1")
            .assertTextContains("EGP 500.00")
        composeRule.onNodeWithTag("dashboard_top_category_meta_c1")
            .assertTextContains("6 transactions", substring = true)
        composeRule.onNodeWithTag("dashboard_top_category_meta_c1")
            .assertTextContains("41%", substring = true)
    }

    private fun trend(): DashboardTrend {
        val buckets = (1..26).map { day ->
            val date = LocalDate.of(2026, 11, day)
            val spend = when (day) {
                5 -> 50_000L
                12 -> 30_000L
                20 -> 43_450L
                else -> 0L
            }
            DashboardTrendBucket(
                start = date,
                endInclusive = date,
                spendMinor = spend,
                label = DashboardText.dateLabel(date),
            )
        }
        return DashboardTrend(
            granularity = DashboardTrendGranularity.DAILY,
            buckets = buckets,
            maxSpendMinor = 50_000,
        )
    }

    private fun category(
        id: String,
        name: String,
        spendMinor: Long,
        count: Int,
        share: Float,
    ) = DashboardCategoryShare(
        categoryId = id,
        name = name,
        icon = null,
        color = null,
        spendMinor = spendMinor,
        count = count,
        share = share,
    )

    private fun profile(id: String, name: String, type: ProfileType) = Profile(
        id = id,
        groupId = "group",
        type = type,
        name = name,
        bankId = "CIB",
        last4 = "1234",
        billingStartDay = null,
        billingCycleDays = null,
        autoCreated = false,
        needsSetup = false,
        createdAt = Instant.parse("2026-01-01T00:00:00Z"),
        updatedAt = Instant.parse("2026-01-01T00:00:00Z"),
    )

    private fun budgetSummary() = DashboardBudgetSummary(
        currency = "EGP",
        rows = listOf(
            budgetRow(BudgetStanding.ON_TRACK, 100_000, 40_000),
            budgetRow(BudgetStanding.ON_TRACK, 100_000, 30_000),
            budgetRow(BudgetStanding.NEAR_LIMIT, 100_000, 85_000),
            budgetRow(BudgetStanding.EXCEEDED, 200_000, 225_000),
        ),
        totalLimitMinor = 500_000,
        totalSpentMinor = 380_000,
    )

    private fun budgetRow(
        standing: BudgetStanding,
        limitMinor: Long,
        spentMinor: Long,
    ): DashboardBudgetRow {
        val budget = Budget(
            id = "budget-$standing-$limitMinor-$spentMinor",
            categoryId = "category",
            amountMinor = limitMinor,
            currency = "EGP",
            periodType = BudgetPeriodType.MONTHLY,
            intervalDays = null,
            startDate = LocalDate.of(2026, 11, 1),
            endDate = null,
            thresholdPercent = 80,
            createdAt = Instant.parse("2026-11-01T00:00:00Z"),
            updatedAt = Instant.parse("2026-11-01T00:00:00Z"),
        )
        return DashboardBudgetRow(
            categoryName = "Category",
            progress = BudgetProgress(
                budget = budget,
                period = null,
                spentMinor = spentMinor,
                creditsMinor = 0L,
                thresholdMinor = 0L,
                standing = standing,
            ),
        )
    }
}
