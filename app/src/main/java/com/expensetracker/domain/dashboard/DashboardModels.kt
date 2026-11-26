package com.expensetracker.domain.dashboard

import com.expensetracker.domain.budget.BudgetMath
import com.expensetracker.domain.budget.BudgetProgress
import com.expensetracker.domain.budget.BudgetStanding
import com.expensetracker.domain.model.Budget
import java.time.LocalDate

/** Min/max `occurredOn` for the selected profile + currency, ignoring the date filter. */
data class DashboardDataBounds(
    val earliestDay: LocalDate?,
    val latestDay: LocalDate?,
) {
    val isEmpty: Boolean get() = earliestDay == null || latestDay == null

    companion object {
        val EMPTY: DashboardDataBounds = DashboardDataBounds(null, null)
    }
}

/**
 * D8 totals for one currency and one profile slice. [debitMinor] is spend
 * (debits only, transfers and cash withdrawals excluded); [creditMinor] is
 * income and is never subtracted from spend.
 */
data class DashboardTotals(
    val debitMinor: Long,
    val debitCount: Int,
    val creditMinor: Long,
) {
    companion object {
        val EMPTY: DashboardTotals = DashboardTotals(
            debitMinor = 0L,
            debitCount = 0,
            creditMinor = 0L,
        )
    }
}

/** One Cairo day of D8 debit spend. */
data class DashboardDaySpend(
    val day: LocalDate,
    val spendMinor: Long,
    val count: Int,
)

/**
 * Raw per-category aggregation. [name]/[icon]/[color] are null when the
 * transaction has no category row (manual rows or a purged category); the
 * display helper supplies [DashboardCategories.UNCATEGORIZED_NAME].
 */
data class DashboardCategoryTotal(
    val categoryId: String?,
    val name: String?,
    val icon: String?,
    val color: String?,
    val spendMinor: Long,
    val count: Int,
)

/**
 * One category row ready for the breakdown band and top list. [share] is a
 * presentation ratio of [spendMinor] over total D8 spend, never a stored
 * amount.
 */
data class DashboardCategoryShare(
    val categoryId: String?,
    val name: String,
    val icon: String?,
    val color: String?,
    val spendMinor: Long,
    val count: Int,
    val share: Float,
) {
    /** Stable key for Canvas/legend state when the category id is null. */
    val key: String get() = categoryId ?: "uncategorized"
}

/** Chart granularity: daily for short ranges, weekly, then monthly. */
enum class DashboardTrendGranularity {
    DAILY,
    WEEKLY,
    MONTHLY,
}

/**
 * One bucket of the trend chart. [start] and [endInclusive] are bank-local and
 * clipped to the selected range, so the first/last bucket of a weekly or
 * monthly trend can be shorter than a full week/month.
 */
data class DashboardTrendBucket(
    val start: LocalDate,
    val endInclusive: LocalDate,
    val spendMinor: Long,
    val label: String,
)

data class DashboardTrend(
    val granularity: DashboardTrendGranularity,
    val buckets: List<DashboardTrendBucket>,
    val maxSpendMinor: Long,
) {
    /** A usable axis needs at least one bucket with a non-zero value. */
    val isEmpty: Boolean get() = buckets.isEmpty() || maxSpendMinor <= 0L

    companion object {
        val EMPTY: DashboardTrend = DashboardTrend(
            granularity = DashboardTrendGranularity.DAILY,
            buckets = emptyList(),
            maxSpendMinor = 0L,
        )
    }
}

/** Pure sorting/share rules for the category breakdown. */
object DashboardCategories {

    const val UNCATEGORIZED_NAME: String = "Uncategorized"

    /**
     * Resolves the safe fallback name, orders by spend descending (name then id
     * as stable tie-breakers), and computes each row's share of [totalSpendMinor].
     * Rows with no spend or no transactions are not part of a spending
     * breakdown.
     */
    fun withShares(
        totals: List<DashboardCategoryTotal>,
        totalSpendMinor: Long,
    ): List<DashboardCategoryShare> {
        val denominator = if (totalSpendMinor > 0L) {
            totalSpendMinor
        } else {
            totals.sumOf { it.spendMinor }
        }
        return totals
            .filter { it.spendMinor > 0L || it.count > 0 }
            .map { total ->
                val name = total.name
                    ?.takeIf { it.isNotBlank() }
                    ?: UNCATEGORIZED_NAME
                DashboardCategoryShare(
                    categoryId = total.categoryId,
                    name = name,
                    icon = total.icon,
                    color = total.color,
                    spendMinor = total.spendMinor,
                    count = total.count,
                    share = if (denominator > 0L) {
                        total.spendMinor.toFloat() / denominator.toFloat()
                    } else {
                        0f
                    },
                )
            }
            .sortedWith(
                compareByDescending<DashboardCategoryShare> { it.spendMinor }
                    .thenBy { it.name.lowercase() }
                    .thenBy { it.categoryId ?: "" },
            )
    }

    /** The ranked list the dashboard shows; the full list still drives the band. */
    fun top(
        rows: List<DashboardCategoryShare>,
        limit: Int = 5,
    ): List<DashboardCategoryShare> = if (limit <= 0) emptyList() else rows.take(limit)
}

/**
 * One budget's current-cycle progress plus its display name. [progress] carries
 * the exact minor-unit amounts, threshold, standing, and presentation fraction.
 */
data class DashboardBudgetRow(
    val categoryName: String,
    val progress: BudgetProgress,
) {
    val budgetId: String get() = progress.budget.id
    val categoryId: String get() = progress.budget.categoryId
    val spentMinor: Long get() = progress.spentMinor
    val limitMinor: Long get() = progress.limitMinor
    val standing: BudgetStanding get() = progress.standing
}

/**
 * Budget status for the selected currency. Totals cover active budgets only
 * (on track / near / over): an ended fixed budget keeps its final spend in the
 * row list but must not inflate the current "budgeted vs spent" band, and an
 * upcoming budget has not started.
 */
data class DashboardBudgetSummary(
    val currency: String,
    val rows: List<DashboardBudgetRow>,
    val totalLimitMinor: Long,
    val totalSpentMinor: Long,
) {
    val onTrackCount: Int get() = count(BudgetStanding.ON_TRACK)
    val nearLimitCount: Int get() = count(BudgetStanding.NEAR_LIMIT)
    val exceededCount: Int get() = count(BudgetStanding.EXCEEDED)
    val endedCount: Int get() = count(BudgetStanding.ENDED)
    val upcomingCount: Int get() = count(BudgetStanding.UPCOMING)
    val activeCount: Int get() = onTrackCount + nearLimitCount + exceededCount
    val isEmpty: Boolean get() = rows.isEmpty()

    private fun count(standing: BudgetStanding): Int =
        rows.count { it.standing == standing }

    companion object {
        val EMPTY: DashboardBudgetSummary = DashboardBudgetSummary(
            currency = "EGP",
            rows = emptyList(),
            totalLimitMinor = 0L,
            totalSpentMinor = 0L,
        )
    }
}

/**
 * Pure budget summary builder shared by the repository and tests. One
 * `BudgetMath.progress` call per budget keeps the dashboard and the Budgets
 * tab on exactly the same definition of a cycle and a standing.
 */
object DashboardBudgetSummaries {

    const val CATEGORY_REMOVED_NAME: String = "Category removed"

    private val ACTIVE_STANDINGS = setOf(
        BudgetStanding.ON_TRACK,
        BudgetStanding.NEAR_LIMIT,
        BudgetStanding.EXCEEDED,
    )

    fun build(
        currency: String,
        budgets: List<Budget>,
        categoryNames: Map<String, String>,
        spendByCategoryId: Map<String, Long>,
        today: LocalDate,
    ): DashboardBudgetSummary {
        val rows = budgets
            .asSequence()
            .filter { it.currency.equals(currency, ignoreCase = true) }
            .map { budget ->
                DashboardBudgetRow(
                    categoryName = categoryNames[budget.categoryId]
                        ?.takeIf { it.isNotBlank() }
                        ?: CATEGORY_REMOVED_NAME,
                    progress = BudgetMath.progress(
                        budget = budget,
                        today = today,
                        spentMinor = spendByCategoryId[budget.categoryId] ?: 0L,
                    ),
                )
            }
            .toList()

        val current = rows.filter { it.standing != BudgetStanding.ENDED }.sortedBy {
            it.categoryName.lowercase()
        }
        val ended = rows.filter { it.standing == BudgetStanding.ENDED }.sortedWith(
            compareByDescending<DashboardBudgetRow> { it.progress.budget.endDate }
                .thenBy { it.categoryName.lowercase() },
        )

        val activeTotals = rows.filter { it.standing in ACTIVE_STANDINGS }

        return DashboardBudgetSummary(
            currency = currency,
            rows = current + ended,
            totalLimitMinor = activeTotals.sumOf { it.limitMinor },
            totalSpentMinor = activeTotals.sumOf { it.spentMinor },
        )
    }
}
