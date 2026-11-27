package com.expensetracker.ui.dashboard

import com.expensetracker.domain.budget.BudgetProgress
import com.expensetracker.domain.budget.BudgetStanding
import com.expensetracker.domain.dashboard.DashboardBudgetRow
import com.expensetracker.domain.dashboard.DashboardBudgetSummary
import com.expensetracker.domain.dashboard.DashboardCategoryShare
import com.expensetracker.domain.dashboard.DashboardDateRange
import com.expensetracker.domain.dashboard.DashboardRangePreset
import com.expensetracker.domain.dashboard.DashboardTrend
import com.expensetracker.domain.dashboard.DashboardTrendBucket
import com.expensetracker.domain.dashboard.DashboardTrendGranularity
import com.expensetracker.domain.model.Budget
import com.expensetracker.domain.model.BudgetPeriodType
import com.expensetracker.domain.model.Profile
import com.expensetracker.domain.model.ProfileFilter
import com.expensetracker.domain.model.ProfileType
import java.time.Instant
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class DashboardTextTest {

    private val today = LocalDate.of(2026, 11, 26)

    @Test
    fun rangeLabelUsesFullDatesAndHandlesUnboundedSides() {
        assertEquals(
            "1 Nov 2026 – 26 Nov 2026",
            DashboardText.rangeLabel(
                DashboardDateRange(LocalDate.of(2026, 11, 1), today),
            ),
        )
        assertEquals(
            "26 Nov 2026",
            DashboardText.rangeLabel(DashboardDateRange(today, today)),
        )
        assertEquals(
            "All time",
            DashboardText.rangeLabel(DashboardDateRange.ALL_TIME),
        )
        assertEquals(
            "Until 26 Nov 2026",
            DashboardText.rangeLabel(DashboardDateRange(null, today)),
        )
    }

    @Test
    fun periodChipShowsPresetOrCustomDates() {
        assertEquals(
            "Last month",
            DashboardText.periodChipLabel(
                DashboardRangePreset.LAST_MONTH,
                DashboardDateRange(null, null),
            ),
        )
        assertEquals(
            "1 Oct 2026 – 31 Oct 2026",
            DashboardText.periodChipLabel(
                DashboardRangePreset.CUSTOM,
                DashboardDateRange(LocalDate.of(2026, 10, 1), LocalDate.of(2026, 10, 31)),
            ),
        )
    }

    @Test
    fun moneyIsMinorUnitAndTabularAxisIsCompact() {
        assertEquals("EGP 1,234.50", DashboardText.formatMoney(123450, "EGP"))
        assertEquals("USD 5.00", DashboardText.formatMoney(500, "USD"))
        assertEquals("1.2k", DashboardText.axisAmount(123450, "EGP"))
        assertEquals("50", DashboardText.axisAmount(5000, "EGP"))
        assertEquals("1.0m", DashboardText.axisAmount(100_000_000, "EGP"))
    }

    @Test
    fun shareNeverRoundsRealSpendingToZero() {
        assertEquals("<1%", DashboardText.shareLabel(0.004f, 100))
        assertEquals("50%", DashboardText.shareLabel(0.5f, 100))
        assertEquals("0%", DashboardText.shareLabel(0f, 0))
    }

    @Test
    fun profileChipIsTruthfulForMissingAndUnassignedProfiles() {
        val profile = profile("p1", "CIB Visa")
        assertNull(DashboardText.profileChipLabel(ProfileFilter.All, listOf(profile)))
        assertEquals(
            "Unassigned",
            DashboardText.profileChipLabel(ProfileFilter.Unassigned, listOf(profile)),
        )
        assertEquals(
            "CIB Visa",
            DashboardText.profileChipLabel(ProfileFilter.Selected("p1"), listOf(profile)),
        )
        assertEquals(
            "Profile",
            DashboardText.profileChipLabel(ProfileFilter.Selected("gone"), listOf(profile)),
        )
    }

    @Test
    fun trendSummaryNamesDatesTotalAndPeak() {
        val trend = DashboardTrend(
            granularity = DashboardTrendGranularity.DAILY,
            buckets = listOf(
                bucket(LocalDate.of(2026, 11, 1), 1000),
                bucket(LocalDate.of(2026, 11, 2), 7000),
                bucket(LocalDate.of(2026, 11, 3), 2000),
            ),
            maxSpendMinor = 7000,
        )

        assertEquals(
            "Daily spending from 1 Nov 2026 to 3 Nov 2026. " +
                "Total EGP 100.00. Peak 2 Nov 2026 at EGP 70.00.",
            DashboardText.trendSummary(trend, "EGP"),
        )
        assertEquals(DashboardText.TREND_EMPTY, DashboardText.trendSummary(DashboardTrend.EMPTY, "EGP"))
    }

    @Test
    fun axisLabelsStayToThreeForCrowdedRanges() {
        val buckets = (1..10).map { day ->
            bucket(LocalDate.of(2026, 11, day), 1000)
        }
        val labels = DashboardText.axisLabels(buckets)
        assertEquals(3, labels.size)
        assertEquals("1 Nov 2026", labels.first())
        assertEquals("5 Nov 2026", labels[1])
        assertEquals("10 Nov 2026", labels.last())
    }

    @Test
    fun bandKeepsTopFiveAndAggregatesTheRest() {
        val categories = (1..7).map { index ->
            DashboardCategoryShare(
                categoryId = "c$index",
                name = "Category $index",
                icon = null,
                color = null,
                spendMinor = (100L - index).coerceAtLeast(1L),
                count = index,
                share = 0.1f,
            )
        }

        val segments = DashboardText.bandSegments(categories)
        assertEquals(6, segments.size)
        assertEquals("Category 1", segments.first().name)
        assertEquals("Other", segments.last().name)
        assertEquals(
            categories.drop(5).sumOf { it.spendMinor },
            segments.last().spendMinor,
        )
        assertEquals(
            categories.drop(5).sumOf { it.count },
            segments.last().count,
        )
    }

    @Test
    fun bandRenamesOtherWhenACategoryAlreadyUsesTheName() {
        val categories = (1..6).map { index ->
            DashboardCategoryShare(
                categoryId = "c$index",
                name = if (index == 1) "Other" else "Category $index",
                icon = null,
                color = null,
                spendMinor = 100L,
                count = 1,
                share = 1f / 6f,
            )
        }

        assertEquals(
            "Other categories",
            DashboardText.bandSegments(categories).last().name,
        )
    }

    @Test
    fun budgetCopyUsesCountsAndMoney() {
        val summary = DashboardBudgetSummary(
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

        assertEquals(
            "2 on track · 1 near limit · 1 over",
            DashboardText.budgetCountsLabel(summary),
        )
        assertEquals(
            "EGP 3,800.00 spent of EGP 5,000.00",
            DashboardText.budgetTotalsLabel(summary),
        )
        assertEquals(
            DashboardText.BUDGET_EMPTY,
            DashboardText.budgetCountsLabel(DashboardBudgetSummary.EMPTY),
        )
        assertEquals(
            DashboardText.BUDGET_NO_ACTIVE,
            DashboardText.budgetCountsLabel(
                summary.copy(
                    rows = listOf(budgetRow(BudgetStanding.ENDED, 100_000, 90_000)),
                ),
            ),
        )
    }

    private fun profile(id: String, name: String): Profile = Profile(
        id = id,
        groupId = "group",
        type = ProfileType.DEBIT,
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

    private fun bucket(day: LocalDate, spendMinor: Long): DashboardTrendBucket =
        DashboardTrendBucket(
            start = day,
            endInclusive = day,
            spendMinor = spendMinor,
            label = DashboardText.dateLabel(day),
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
