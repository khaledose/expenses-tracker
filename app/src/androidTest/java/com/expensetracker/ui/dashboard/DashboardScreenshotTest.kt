package com.expensetracker.ui.dashboard

import android.graphics.Bitmap
import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.unit.Density
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.expensetracker.domain.budget.BudgetProgress
import com.expensetracker.domain.budget.BudgetStanding
import com.expensetracker.domain.dashboard.DashboardBudgetRow
import com.expensetracker.domain.dashboard.DashboardBudgetSummary
import com.expensetracker.domain.dashboard.DashboardCategoryShare
import com.expensetracker.domain.dashboard.DashboardDataBounds
import com.expensetracker.domain.dashboard.DashboardDateRange
import com.expensetracker.domain.dashboard.DashboardTotals
import com.expensetracker.domain.dashboard.DashboardTrend
import com.expensetracker.domain.dashboard.DashboardTrendBucket
import com.expensetracker.domain.dashboard.DashboardTrendGranularity
import com.expensetracker.domain.model.Budget
import com.expensetracker.domain.model.BudgetPeriodType
import com.expensetracker.domain.model.Profile
import com.expensetracker.domain.model.ProfileType
import com.expensetracker.ui.theme.ExpensesTrackerTheme
import java.io.File
import java.time.Instant
import java.time.LocalDate
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Captures light/dark/font-scale-1.3 evidence for the Dashboard. PNGs land in
 * the app's external files directory and are pulled by the validation step.
 */
@RunWith(AndroidJUnit4::class)
class DashboardScreenshotTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private data class Shot(
        val dark: Boolean = false,
        val fontScale: Float = 1f,
    )

    private val shot = mutableStateOf(Shot())

    private val today = LocalDate.of(2026, 11, 26)

    @Test
    fun capturesDashboardInLightDarkAndLargeFont() {
        composeRule.setContent {
            val current = shot.value
            ExpensesTrackerTheme(darkTheme = current.dark) {
                CompositionLocalProvider(
                    LocalDensity provides Density(
                        density = LocalDensity.current.density,
                        fontScale = current.fontScale,
                    ),
                ) {
                    DashboardContent(
                        state = state(),
                        actions = DashboardActions(),
                        onOpenBudgets = {},
                    )
                }
            }
        }

        capture("dashboard_light.png", Shot(), scrollTo = "dashboard_summary")
        capture("dashboard_dark.png", Shot(dark = true), scrollTo = "dashboard_summary")
        capture(
            "dashboard_font1.3.png",
            Shot(fontScale = 1.3f),
            scrollTo = "dashboard_summary",
        )
        capture(
            "dashboard_categories_light.png",
            Shot(),
            scrollTo = "dashboard_category_band",
        )
        capture(
            "dashboard_categories_dark.png",
            Shot(dark = true),
            scrollTo = "dashboard_category_band",
        )
        capture(
            "dashboard_categories_font1.3.png",
            Shot(fontScale = 1.3f),
            scrollTo = "dashboard_category_band",
        )
    }

    private fun capture(name: String, target: Shot, scrollTo: String) {
        shot.value = target
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("dashboard_list")
            .performScrollToNode(hasTestTag(scrollTo))
        composeRule.waitForIdle()
        InstrumentationRegistry.getInstrumentation().waitForIdleSync()
        Thread.sleep(250)
        val bitmap: Bitmap = InstrumentationRegistry.getInstrumentation()
            .uiAutomation
            .takeScreenshot()
        val directory = File(
            InstrumentationRegistry.getInstrumentation()
                .targetContext
                .getExternalFilesDir(null),
            "dashboard-screens",
        ).apply { mkdirs() }
        val file = File(directory, name)
        file.outputStream().use { output ->
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, output)
        }
        assertTrue("Missing screenshot $name", file.length() > 0L)
    }

    private fun state(): DashboardUiState {
        val range = DashboardDateRange(LocalDate.of(2026, 11, 1), today)
        val categories = listOf(
            category("c1", "Groceries", 50_000, 6, 0.4051f),
            category("c2", "Dining", 30_000, 3, 0.2430f),
            category("c3", "Transport", 20_000, 2, 0.1620f),
            category("c4", "Health", 10_000, 1, 0.0810f),
            category("c5", "Shopping", 8_000, 1, 0.0648f),
            category("c6", "Subscriptions", 5_450, 1, 0.0441f),
        )
        return DashboardUiState(
            loading = false,
            filter = DashboardFilter(),
            range = range,
            today = today,
            profiles = listOf(
                profile("p1", "CIB Visa", ProfileType.CREDIT),
                profile("p2", "Cash", ProfileType.CASH),
            ),
            availableCurrencies = listOf("EGP", "USD"),
            totals = DashboardTotals(
                debitMinor = 123_450,
                debitCount = 12,
                creditMinor = 500_000,
            ),
            categories = categories,
            topCategories = categories.take(5),
            trend = trend(),
            budgetSummary = budgetSummary(),
            dataBounds = DashboardDataBounds(
                earliestDay = LocalDate.of(2026, 1, 1),
                latestDay = today,
            ),
        )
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
        color = if (id == "c1") "#006B57" else null,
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
