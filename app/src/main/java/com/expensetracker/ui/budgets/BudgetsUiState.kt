package com.expensetracker.ui.budgets

import com.expensetracker.data.repository.BudgetSpend
import com.expensetracker.domain.budget.BudgetMath
import com.expensetracker.domain.budget.BudgetProgress
import com.expensetracker.domain.budget.BudgetStanding
import com.expensetracker.domain.model.Budget
import com.expensetracker.domain.model.BudgetPeriodType
import com.expensetracker.domain.model.CategoryRecord
import java.time.LocalDate

/** Text tone for a budget standing; always paired with a label, never color-only. */
enum class BudgetTone {
    NEUTRAL,
    NEAR,
    OVER,
}

/** One flat budget row, formatted once per data emission. */
data class BudgetRowDisplay(
    val budgetId: String,
    val categoryId: String,
    val categoryName: String,
    val periodLabel: String,
    val spentLabel: String,
    val limitLabel: String,
    val statusLabel: String,
    val thresholdLabel: String?,
    val thresholdPercent: Int,
    val progressFraction: Float,
    val standing: BudgetStanding,
    val tone: BudgetTone,
    val creditsLabel: String?,
    val testTag: String,
)

/** Section header plus rows; empty groups are omitted by [BudgetRows]. */
data class BudgetGroupDisplay(
    val title: String,
    val rows: List<BudgetRowDisplay>,
)

/**
 * Pure list mapper. Active (and upcoming) budgets come first alphabetically;
 * ended fixed budgets follow, newest end first. Progress comes from
 * [BudgetMath] so the list and the alert evaluator cannot disagree.
 */
object BudgetRows {

    fun build(
        budgets: List<Budget>,
        categories: List<CategoryRecord>,
        spends: Map<String, BudgetSpend>,
        today: LocalDate,
    ): List<BudgetGroupDisplay> {
        if (budgets.isEmpty()) return emptyList()
        val names = categories.associate { it.id to it.name }
        val progressByBudget = budgets.map { budget ->
            val spend = spends[budget.categoryId] ?: BudgetSpend.NONE
            BudgetMath.progress(
                budget = budget,
                today = today,
                spentMinor = spend.debitMinor,
                creditsMinor = spend.creditMinor,
            )
        }

        val active = progressByBudget
            .filter { it.standing != BudgetStanding.ENDED }
            .map { row(it, names) }
            .sortedBy { it.categoryName.lowercase() }

        val ended = progressByBudget
            .filter { it.standing == BudgetStanding.ENDED }
            .sortedWith(
                compareByDescending<BudgetProgress> { it.budget.endDate }
                    .thenBy { names[it.budget.categoryId]?.lowercase() ?: "" },
            )
            .map { row(it, names) }

        return buildList {
            if (active.isNotEmpty()) add(BudgetGroupDisplay(BudgetsText.ACTIVE_SECTION, active))
            if (ended.isNotEmpty()) add(BudgetGroupDisplay(BudgetsText.ENDED_SECTION, ended))
        }
    }

    private fun row(progress: BudgetProgress, names: Map<String, String>): BudgetRowDisplay {
        val budget = progress.budget
        val tone = when (progress.standing) {
            BudgetStanding.EXCEEDED -> BudgetTone.OVER
            BudgetStanding.NEAR_LIMIT -> BudgetTone.NEAR
            else -> BudgetTone.NEUTRAL
        }
        return BudgetRowDisplay(
            budgetId = budget.id,
            categoryId = budget.categoryId,
            categoryName = names[budget.categoryId] ?: "Category removed",
            periodLabel = BudgetsText.periodLabel(budget, progress.period),
            spentLabel = BudgetsText.formatMoney(progress.spentMinor, budget.currency),
            limitLabel = BudgetsText.formatMoney(progress.limitMinor, budget.currency),
            statusLabel = BudgetsText.statusLabel(progress),
            thresholdLabel = if (progress.standing == BudgetStanding.ENDED) {
                null
            } else {
                BudgetsText.thresholdLabel(progress)
            },
            thresholdPercent = budget.thresholdPercent,
            progressFraction = progress.usedFraction,
            standing = progress.standing,
            tone = tone,
            creditsLabel = BudgetsText.creditsLabel(progress),
            testTag = "budget_row_${budget.id}",
        )
    }
}

/** Editable form state; errors are per-field so they can render inline. */
data class BudgetFormState(
    val budgetId: String? = null,
    val amountInput: String = "",
    val currency: String = "EGP",
    val categoryId: String? = null,
    val periodType: BudgetPeriodType = BudgetPeriodType.MONTHLY,
    val intervalInput: String = "30",
    val startDate: LocalDate,
    val endDate: LocalDate? = null,
    val thresholdInput: String = "80",
    val amountError: String? = null,
    val currencyError: String? = null,
    val categoryError: String? = null,
    val intervalError: String? = null,
    val dateError: String? = null,
    val thresholdError: String? = null,
    val generalError: String? = null,
) {
    val isEditing: Boolean get() = budgetId != null

    val title: String get() = if (isEditing) BudgetsText.EDIT_TITLE else BudgetsText.ADD_TITLE

    fun withErrorsCleared(): BudgetFormState = copy(
        amountError = null,
        currencyError = null,
        categoryError = null,
        intervalError = null,
        dateError = null,
        thresholdError = null,
        generalError = null,
    )
}

/** Whole-screen state for the Budgets destination. */
data class BudgetsUiState(
    val loading: Boolean = true,
    val groups: List<BudgetGroupDisplay> = emptyList(),
    val categories: List<CategoryRecord> = emptyList(),
    val budgetedCategoryIds: Set<String> = emptySet(),
    val defaultThresholdPercent: Int = 80,
    val form: BudgetFormState? = null,
    val saving: Boolean = false,
    val loadError: String? = null,
) {
    val isEmpty: Boolean get() = !loading && loadError == null && groups.isEmpty()
}
