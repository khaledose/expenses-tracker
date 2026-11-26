package com.expensetracker.domain.budget

import com.expensetracker.domain.model.Budget
import com.expensetracker.domain.model.BudgetPeriodType
import com.expensetracker.domain.parse.CurrencyCodes

/**
 * Validation failures the budgets repository can report. Each has a short,
 * user-facing sentence so the form can show it inline without a second mapping
 * table. [DUPLICATE_CATEGORY] is a product rule (one budget per category,
 * globally across profiles), not a database constraint.
 */
enum class BudgetValidationError {
    AMOUNT_NOT_POSITIVE,
    CURRENCY_INVALID,
    CATEGORY_REQUIRED,
    CATEGORY_NOT_FOUND,
    DUPLICATE_CATEGORY,
    INTERVAL_REQUIRED,
    END_DATE_REQUIRED,
    END_BEFORE_START,
    UNEXPECTED_INTERVAL,
    UNEXPECTED_END_DATE,
    THRESHOLD_OUT_OF_RANGE,
    NOT_FOUND;

    val message: String
        get() = when (this) {
            AMOUNT_NOT_POSITIVE -> "Enter an amount greater than zero."
            CURRENCY_INVALID -> "Enter a valid three-letter currency."
            CATEGORY_REQUIRED -> "Choose a category."
            CATEGORY_NOT_FOUND -> "That category no longer exists."
            DUPLICATE_CATEGORY -> "A budget already exists for that category."
            INTERVAL_REQUIRED -> "Enter how many days each period lasts."
            END_DATE_REQUIRED -> "Choose an end date for a fixed budget."
            END_BEFORE_START -> "The end date must be on or after the start date."
            UNEXPECTED_INTERVAL -> "Only an every-N-days budget has an interval."
            UNEXPECTED_END_DATE -> "Only a fixed budget has an end date."
            THRESHOLD_OUT_OF_RANGE -> "Choose a threshold between 1% and 100%."
            NOT_FOUND -> "That budget no longer exists."
        }
}

/** Result of a create or update attempt. */
sealed interface BudgetWriteResult {
    data object Saved : BudgetWriteResult

    /** One or more problems; [errors] is sorted and never empty. */
    data class Invalid(val errors: List<BudgetValidationError>) : BudgetWriteResult
}

/**
 * Pure shape validation. Duplicate-category and category-existence checks need
 * storage and live in the repository; everything else is here so the form and
 * the repository share exactly one rule set.
 */
object BudgetValidation {

    fun validate(budget: Budget): List<BudgetValidationError> {
        val errors = mutableSetOf<BudgetValidationError>()

        if (budget.amountMinor <= 0L) errors += BudgetValidationError.AMOUNT_NOT_POSITIVE
        if (!CurrencyCodes.isKnown(budget.currency)) {
            errors += BudgetValidationError.CURRENCY_INVALID
        }
        if (budget.categoryId.isBlank()) errors += BudgetValidationError.CATEGORY_REQUIRED
        if (budget.thresholdPercent !in 1..100) {
            errors += BudgetValidationError.THRESHOLD_OUT_OF_RANGE
        }

        when (budget.periodType) {
            BudgetPeriodType.WEEKLY, BudgetPeriodType.MONTHLY -> {
                if (budget.intervalDays != null) {
                    errors += BudgetValidationError.UNEXPECTED_INTERVAL
                }
                if (budget.endDate != null) {
                    errors += BudgetValidationError.UNEXPECTED_END_DATE
                }
            }

            BudgetPeriodType.EVERY_N_DAYS -> {
                if (budget.intervalDays == null || budget.intervalDays < 1) {
                    errors += BudgetValidationError.INTERVAL_REQUIRED
                }
                if (budget.endDate != null) {
                    errors += BudgetValidationError.UNEXPECTED_END_DATE
                }
            }

            BudgetPeriodType.FIXED -> {
                if (budget.intervalDays != null) {
                    errors += BudgetValidationError.UNEXPECTED_INTERVAL
                }
                val end = budget.endDate
                when {
                    end == null -> errors += BudgetValidationError.END_DATE_REQUIRED
                    end.isBefore(budget.startDate) -> errors += BudgetValidationError.END_BEFORE_START
                }
            }
        }

        return errors.sortedBy { it.ordinal }
    }
}
