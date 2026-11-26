package com.expensetracker.ui.categories

/** Static copy for the Categories surface. Pure so it is unit-testable. */
object CategoriesText {

    const val TITLE = "Categories"
    const val ADD = "Add category"
    const val EMPTY_TITLE = "No categories"
    const val EMPTY_MESSAGE = "Add a category to group spending."
    const val EMPTY_ACTION = "Add category"
    const val LOAD_ERROR = "Could not read categories."
    const val EDIT_ACTION = "Edit category"

    const val ADD_TITLE = "Add category"
    const val EDIT_TITLE = "Edit category"
    const val NAME_LABEL = "Name"
    const val ICON_SECTION = "Icon"
    const val COLOR_SECTION = "Color"
    const val SAVE = "Save category"
    const val SAVING = "Saving..."
    const val CANCEL = "Cancel"

    const val REMOVE = "Remove category"
    const val REMOVE_TITLE = "Remove \"%s\"?"
    const val REMOVE_MESSAGE =
        "Its transactions move to the category you choose. This cannot be undone."
    const val DESTINATION_LABEL = "Move transactions to"
    const val BUDGET_SECTION = "Budget"
    const val BUDGET_MOVE = "Move budget"
    const val BUDGET_DELETE = "Delete budget"
    const val BUDGET_MOVE_SUPPORT = "The limit follows the transactions."
    const val BUDGET_DELETE_SUPPORT = "The limit is removed; past spending stays."
    const val REMOVE_CONFIRM = "Remove"
    const val OTHER_PROTECTION =
        "Other is the parser fallback and cannot be removed."

    const val SEEDED_SUPPORT = "Built-in"

    fun usageLabel(count: Int): String = when {
        count <= 0 -> "No transactions"
        count == 1 -> "1 transaction"
        else -> "$count transactions"
    }

    fun rowSupport(isSeeded: Boolean, transactionCount: Int): String {
        val kind = if (isSeeded) SEEDED_SUPPORT else "Custom"
        return "$kind · ${usageLabel(transactionCount)}"
    }

    fun removeTitle(name: String): String = REMOVE_TITLE.format(name)

    fun movedMessage(transactionsMoved: Int, destinationName: String): String = when {
        transactionsMoved <= 0 -> "Category removed."
        transactionsMoved == 1 -> "Moved 1 transaction to $destinationName."
        else -> "Moved $transactionsMoved transactions to $destinationName."
    }
}
