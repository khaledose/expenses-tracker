package com.expensetracker.domain.dashboard

import com.expensetracker.domain.budget.BudgetStanding
import com.expensetracker.domain.model.Budget
import com.expensetracker.domain.model.BudgetPeriodType
import java.time.Instant
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DashboardBudgetSummariesTest {

    private val now: Instant = Instant.parse("2026-11-20T10:00:00Z")
    private val today: LocalDate = LocalDate.of(2026, 11, 25)

    @Test
    fun standingsCountsAndActiveTotals() {
        val budgets = listOf(
            budget("groceries", 100_000L, BudgetPeriodType.MONTHLY),
            budget("dining", 100_000L, BudgetPeriodType.MONTHLY),
            budget("shopping", 50_000L, BudgetPeriodType.MONTHLY),
            budget(
                id = "transport",
                amountMinor = 50_000L,
                type = BudgetPeriodType.FIXED,
                start = LocalDate.of(2026, 11, 1),
                end = LocalDate.of(2026, 11, 10),
            ),
            budget(
                id = "health",
                amountMinor = 20_000L,
                type = BudgetPeriodType.FIXED,
                start = LocalDate.of(2026, 12, 1),
                end = LocalDate.of(2026, 12, 31),
            ),
            budget(
                id = "usd-travel",
                amountMinor = 999_000L,
                type = BudgetPeriodType.MONTHLY,
                currency = "USD",
            ),
        )

        val summary = DashboardBudgetSummaries.build(
            currency = "EGP",
            budgets = budgets,
            categoryNames = mapOf(
                "groceries" to "Groceries",
                "dining" to "Dining",
                "shopping" to "Shopping",
                "transport" to "Transport",
            ),
            spendByCategoryId = mapOf(
                "groceries" to 90_000L,
                "dining" to 120_000L,
                "shopping" to 1_000L,
                "transport" to 40_000L,
            ),
            today = today,
        )

        assertEquals(EGP, summary.currency)
        assertEquals(5, summary.rows.size)
        assertEquals(1, summary.onTrackCount)
        assertEquals(1, summary.nearLimitCount)
        assertEquals(1, summary.exceededCount)
        assertEquals(1, summary.endedCount)
        assertEquals(1, summary.upcomingCount)
        assertEquals(3, summary.activeCount)

        // Active budgets only: ended and upcoming rows never inflate the band.
        assertEquals(250_000L, summary.totalLimitMinor)
        assertEquals(211_000L, summary.totalSpentMinor)

        assertEquals(BudgetStanding.EXCEEDED, summary.rows.first { it.categoryId == "dining" }.standing)
        assertEquals(BudgetStanding.NEAR_LIMIT, summary.rows.first { it.categoryId == "groceries" }.standing)
        assertEquals(BudgetStanding.ON_TRACK, summary.rows.first { it.categoryId == "shopping" }.standing)
        assertEquals(BudgetStanding.ENDED, summary.rows.last().standing)
        assertEquals("Transport", summary.rows.last().categoryName)

        // A missing category row has a safe display fallback.
        assertEquals(
            DashboardBudgetSummaries.CATEGORY_REMOVED_NAME,
            summary.rows.first { it.categoryId == "health" }.categoryName,
        )
    }

    @Test
    fun noBudgetsProducesAnEmptySummary() {
        val summary = DashboardBudgetSummaries.build(
            currency = EGP,
            budgets = emptyList(),
            categoryNames = emptyMap(),
            spendByCategoryId = emptyMap(),
            today = today,
        )

        assertTrue(summary.isEmpty)
        assertEquals(0, summary.activeCount)
        assertEquals(0L, summary.totalLimitMinor)
        assertEquals(0L, summary.totalSpentMinor)
    }

    @Test
    fun budgetsInAnotherCurrencyAreIgnored() {
        val summary = DashboardBudgetSummaries.build(
            currency = "USD",
            budgets = listOf(budget("groceries", 100_000L, BudgetPeriodType.MONTHLY)),
            categoryNames = mapOf("groceries" to "Groceries"),
            spendByCategoryId = mapOf("groceries" to 50_000L),
            today = today,
        )

        assertTrue(summary.isEmpty)
    }

    private fun budget(
        id: String,
        amountMinor: Long,
        type: BudgetPeriodType,
        start: LocalDate = LocalDate.of(2026, 11, 1),
        end: LocalDate? = null,
        currency: String = EGP,
    ): Budget = Budget(
        id = id,
        categoryId = id,
        amountMinor = amountMinor,
        currency = currency,
        periodType = type,
        intervalDays = null,
        startDate = start,
        endDate = end,
        thresholdPercent = 80,
        createdAt = now,
        updatedAt = now,
    )

    private companion object {
        const val EGP = "EGP"
    }
}
