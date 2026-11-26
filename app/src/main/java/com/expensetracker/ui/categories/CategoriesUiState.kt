package com.expensetracker.ui.categories

import com.expensetracker.domain.model.Category
import com.expensetracker.domain.model.CategoryRecord
import com.expensetracker.ui.components.CategoryVisuals

/** One flat row in the Categories list, formatted once per data emission. */
data class CategoryRowDisplay(
    val id: String,
    val name: String,
    val iconKey: String,
    val colorHex: String,
    val systemKey: String?,
    val transactionCount: Int,
    val hasBudget: Boolean,
) {
    val isSeeded: Boolean get() = systemKey != null

    /** D1: the parser/LLM fallback must always resolve to an active row. */
    val isOtherFallback: Boolean get() = systemKey == Category.OTHER.name

    val supporting: String get() = CategoriesText.rowSupport(isSeeded, transactionCount)

    val testTag: String get() = "category_row_$id"
}

/** What happens to a removed category's budget. */
enum class CategoryBudgetAction {
    MOVE,
    DELETE,
}

/** Add/edit form state; errors render inline next to their field. */
data class CategoryFormState(
    val categoryId: String? = null,
    val systemKey: String? = null,
    val name: String = "",
    val iconKey: String = CategoryVisuals.DEFAULT_ICON_KEY,
    val colorHex: String = CategoryVisuals.DEFAULT_COLOR_HEX,
    /**
     * Values the row had when the form opened. An edit may keep a legacy value
     * that is outside the authored palette (for example a synced or pre-v5
     * color); only a *new* choice must come from the palette.
     */
    val initialIconKey: String? = null,
    val initialColorHex: String? = null,
    val nameError: String? = null,
    val iconError: String? = null,
    val colorError: String? = null,
    val generalError: String? = null,
) {
    val isEditing: Boolean get() = categoryId != null
    val isSeeded: Boolean get() = systemKey != null
    val isOtherFallback: Boolean get() = systemKey == Category.OTHER.name
    val title: String get() = if (isEditing) CategoriesText.EDIT_TITLE else CategoriesText.ADD_TITLE

    val keepsInitialIcon: Boolean
        get() = isEditing && initialIconKey != null && iconKey == initialIconKey

    val keepsInitialColor: Boolean
        get() = isEditing && initialColorHex != null &&
            colorHex.equals(initialColorHex, ignoreCase = true)

    fun withErrorsCleared(): CategoryFormState = copy(
        nameError = null,
        iconError = null,
        colorError = null,
        generalError = null,
    )
}

/**
 * Destructive confirmation state. The destination is mandatory; the budget
 * choice only appears when the source actually has one.
 */
data class CategoryDeleteState(
    val categoryId: String,
    val categoryName: String,
    val hasBudget: Boolean,
    val destinationId: String? = null,
    val budgetAction: CategoryBudgetAction = CategoryBudgetAction.MOVE,
    val destinationError: String? = null,
    val generalError: String? = null,
)

/** Whole-surface state for the Categories destination. */
data class CategoriesUiState(
    val loading: Boolean = true,
    val categories: List<CategoryRecord> = emptyList(),
    val rows: List<CategoryRowDisplay> = emptyList(),
    val form: CategoryFormState? = null,
    val delete: CategoryDeleteState? = null,
    val saving: Boolean = false,
    val loadError: String? = null,
    val message: String? = null,
) {
    val isEmpty: Boolean get() = !loading && loadError == null && rows.isEmpty()
}
