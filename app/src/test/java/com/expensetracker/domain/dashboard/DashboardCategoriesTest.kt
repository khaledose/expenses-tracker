package com.expensetracker.domain.dashboard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DashboardCategoriesTest {

    @Test
    fun categoriesAreOrderedBySpendThenName() {
        val shares = DashboardCategories.withShares(
            totals = listOf(
                total("dining", "Dining", 20_000L, 2),
                total("groceries", "Groceries", 50_000L, 3),
                total("other", "Other", 20_000L, 1),
            ),
            totalSpendMinor = 90_000L,
        )

        assertEquals(
            listOf("Groceries", "Dining", "Other"),
            shares.map { it.name },
        )
        assertEquals(0.5555556f, shares[0].share, 0.0001f)
        assertEquals(0.22222222f, shares[1].share, 0.0001f)
        assertEquals(0.22222222f, shares[2].share, 0.0001f)
    }

    @Test
    fun aMissingCategoryUsesTheSafeFallbackName() {
        val shares = DashboardCategories.withShares(
            totals = listOf(
                DashboardCategoryTotal(
                    categoryId = null,
                    name = null,
                    icon = null,
                    color = null,
                    spendMinor = 10_000L,
                    count = 1,
                ),
                DashboardCategoryTotal(
                    categoryId = "deleted-category",
                    name = " ",
                    icon = null,
                    color = null,
                    spendMinor = 5_000L,
                    count = 1,
                ),
            ),
            totalSpendMinor = 15_000L,
        )

        assertEquals(DashboardCategories.UNCATEGORIZED_NAME, shares[0].name)
        assertEquals(DashboardCategories.UNCATEGORIZED_NAME, shares[1].name)
        assertEquals("uncategorized", shares[0].key)
        assertEquals("deleted-category", shares[1].key)
    }

    @Test
    fun sharesFallBackToTheRowSumWhenTheTotalIsMissing() {
        val shares = DashboardCategories.withShares(
            totals = listOf(
                total("a", "A", 3_000L, 1),
                total("b", "B", 1_000L, 1),
            ),
            totalSpendMinor = 0L,
        )

        assertEquals(0.75f, shares[0].share, 0.0001f)
        assertEquals(0.25f, shares[1].share, 0.0001f)
    }

    @Test
    fun zeroSpendWithNoRowsHasNoCategories() {
        assertTrue(DashboardCategories.withShares(emptyList(), 0L).isEmpty())
    }

    @Test
    fun topKeepsTheFirstFiveOnly() {
        val rows = DashboardCategories.withShares(
            totals = (1..8).map { index ->
                total("category-$index", "Category $index", index * 1_000L, index)
            },
            totalSpendMinor = 36_000L,
        )

        val top = DashboardCategories.top(rows)

        assertEquals(5, top.size)
        assertEquals(
            listOf(8_000L, 7_000L, 6_000L, 5_000L, 4_000L),
            top.map { it.spendMinor },
        )
        assertEquals(rows.take(5), top)
    }

    private fun total(
        id: String,
        name: String,
        spendMinor: Long,
        count: Int,
    ): DashboardCategoryTotal = DashboardCategoryTotal(
        categoryId = id,
        name = name,
        icon = "category",
        color = "#006B57",
        spendMinor = spendMinor,
        count = count,
    )
}
