package com.expensetracker.ui.budgets

import com.expensetracker.data.repository.BudgetSpend
import com.expensetracker.domain.budget.BudgetStanding
import com.expensetracker.domain.model.Budget
import com.expensetracker.domain.model.BudgetPeriodType
import com.expensetracker.domain.model.CategoryRecord
import java.time.Instant
import java.time.LocalDate
import java.util.UUID
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BudgetRowsTest {

    private val today = LocalDate.of(2026, 11, 26)
    private val now = Instant.parse("2026-11-01T00:00:00Z")

    private fun budget(
        categoryId: String,
        type: BudgetPeriodType = BudgetPeriodType.MONTHLY,
        amountMinor: Long = 100_000L,
        thresholdPercent: Int = 80,
        start: LocalDate = LocalDate.of(2026, 11, 1),
        end: LocalDate? = null,
    ): Budget = Budget(
        id = UUID.randomUUID().toString(),
        categoryId = categoryId,
        amountMinor = amountMinor,
        currency = "EGP",
        periodType = type,
        intervalDays = null,
        startDate = start,
        endDate = end,
        thresholdPercent = thresholdPercent,
        createdAt = now,
        updatedAt = now,
    )

    private fun category(id: String, name: String) = CategoryRecord(
        id = id,
        systemKey = null,
        name = name,
        icon = "",
        color = "",
        createdAt = now,
        updatedAt = now,
    )

    @Test
    fun activeBudgetsComeFirstAndEndedFixedBudgetsAreGroupedLast() {
        val groceries = budget("groceries")
        val dining = budget(
            categoryId = "dining",
            type = BudgetPeriodType.FIXED,
            start = LocalDate.of(2026, 11, 1),
            end = LocalDate.of(2026, 11, 20),
        )
        val groups = BudgetRows.build(
            budgets = listOf(dining, groceries),
            categories = listOf(category("groceries", "Groceries"), category("dining", "Dining")),
            spends = mapOf(
                "groceries" to BudgetSpend(85_000L, 0L),
                "dining" to BudgetSpend(20_000L, 0L),
            ),
            today = today,
        )

        assertEquals(listOf("Active", "Ended"), groups.map { it.title })
        assertEquals("Groceries", groups[0].rows.single().categoryName)
        assertEquals("Dining", groups[1].rows.single().categoryName)
        assertEquals(BudgetStanding.ENDED, groups[1].rows.single().standing)
        assertEquals("Ended 20 Nov 2026", groups[1].rows.single().statusLabel)
        assertNull(groups[1].rows.single().thresholdLabel)
    }

    @Test
    fun nearRowCarriesEveryPieceOfTextTheRowRenders() {
        val groups = BudgetRows.build(
            budgets = listOf(budget("groceries")),
            categories = listOf(category("groceries", "Groceries")),
            spends = mapOf("groceries" to BudgetSpend(85_000L, 12_000L)),
            today = today,
        )

        val row = groups.single().rows.single()
        assertEquals("Monthly · November 2026", row.periodLabel)
        assertEquals("EGP 850.00", row.spentLabel)
        assertEquals("EGP 1,000.00", row.limitLabel)
        assertEquals("Near limit · EGP 150.00 left", row.statusLabel)
        assertEquals("Alert at 80%", row.thresholdLabel)
        assertEquals("EGP 120.00 credited this period", row.creditsLabel)
        assertEquals(BudgetTone.NEAR, row.tone)
        assertEquals(0.85f, row.progressFraction)
        assertEquals("budget_row_${row.budgetId}", row.testTag)
    }

    @Test
    fun overRowSaysOverByTheExcess() {
        val groups = BudgetRows.build(
            budgets = listOf(budget("groceries")),
            categories = listOf(category("groceries", "Groceries")),
            spends = mapOf("groceries" to BudgetSpend(125_000L, 0L)),
            today = today,
        )

        val row = groups.single().rows.single()
        assertEquals("Over by EGP 250.00", row.statusLabel)
        assertEquals(BudgetTone.OVER, row.tone)
        assertEquals(1f, row.progressFraction)
    }

    @Test
    fun upcomingFixedBudgetIsActiveGroupWithAStartsLabel() {
        val groups = BudgetRows.build(
            budgets = listOf(
                budget(
                    categoryId = "travel",
                    type = BudgetPeriodType.FIXED,
                    start = LocalDate.of(2026, 12, 1),
                    end = LocalDate.of(2026, 12, 10),
                ),
            ),
            categories = listOf(category("travel", "Travel")),
            spends = emptyMap(),
            today = today,
        )

        val row = groups.single().rows.single()
        assertEquals("Starts 1 Dec 2026", row.statusLabel)
        assertEquals(BudgetStanding.UPCOMING, row.standing)
        assertEquals("1-10 Dec 2026", row.periodLabel)
        assertNull(row.creditsLabel)
    }

    @Test
    fun emptyBudgetsProduceNoGroups() {
        assertTrue(
            BudgetRows.build(
                budgets = emptyList(),
                categories = emptyList(),
                spends = emptyMap(),
                today = today,
            ).isEmpty(),
        )
    }

    @Test
    fun moneyAndRangeFormatting() {
        assertEquals("EGP 1,234.56", BudgetsText.formatMoney(123_456L, "EGP"))
        assertEquals("USD 5.00", BudgetsText.formatMoney(500L, "USD"))
        assertEquals(
            "23-29 Nov 2026",
            BudgetsText.shortRange(LocalDate.of(2026, 11, 23), LocalDate.of(2026, 11, 29)),
        )
        assertEquals(
            "28 Dec 2026 - 3 Jan 2027",
            BudgetsText.shortRange(LocalDate.of(2026, 12, 28), LocalDate.of(2027, 1, 3)),
        )
        assertEquals(
            "Weekly · 23-29 Nov 2026",
            BudgetsText.periodLabel(
                budget("groceries", type = BudgetPeriodType.WEEKLY),
                com.expensetracker.domain.budget.BudgetPeriods.periodFor(
                    budget("groceries", type = BudgetPeriodType.WEEKLY),
                    today,
                ),
            ),
        )
    }
}
