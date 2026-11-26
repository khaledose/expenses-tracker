package com.expensetracker.domain.model

/**
 * Category management outcomes. Writes return these instead of throwing because
 * an invalid name or a missing delete destination is expected form input; the
 * screen maps each error back to its field or dialog line.
 */
enum class CategoryValidationError(val message: String) {
    NAME_REQUIRED("Enter a category name."),
    NAME_TOO_LONG("Use 40 characters or fewer."),
    NAME_DUPLICATE("That name is already used."),
    ICON_INVALID("Choose an icon from the palette."),
    COLOR_INVALID("Choose a color from the palette."),
    NOT_FOUND("This category no longer exists."),
    OTHER_PROTECTED("Other is the parser fallback and cannot be removed."),
    DESTINATION_REQUIRED("Choose where the transactions go."),
    DESTINATION_NOT_FOUND("That category no longer exists."),
    DESTINATION_SAME("Choose a different category."),
    DESTINATION_BUDGET_EXISTS("That category already has a budget. Delete this one instead."),
}

/** Result of creating or editing a category. */
sealed interface CategoryWriteResult {
    data class Saved(val category: CategoryRecord) : CategoryWriteResult

    data class Invalid(val errors: List<CategoryValidationError>) : CategoryWriteResult
}

/** What happens to the deleted category's budget, confirmed by the user. */
enum class CategoryBudgetDisposition {
    MOVE_TO_DESTINATION,
    DELETE,
}

/**
 * Result of removing a category after its transactions and budget were moved
 * or deleted. [transactionsMoved] is the number of transactions re-parented to
 * the destination; every one of them was re-queued for sync.
 */
sealed interface CategoryDeleteResult {
    data class Deleted(
        val transactionsMoved: Int,
        val budgetMoved: Boolean,
        val budgetDeleted: Boolean,
    ) : CategoryDeleteResult

    data class Invalid(val errors: List<CategoryValidationError>) : CategoryDeleteResult
}
