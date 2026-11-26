package com.expensetracker.ui.merchants

/** Static copy for the Merchants surface. Pure so it is unit-testable. */
object MerchantsText {

    const val TITLE = "Merchants"
    const val SEARCH_LABEL = "Search merchants"
    const val SEARCH_PLACEHOLDER = "Name or alias"
    const val SEARCH_CLEAR = "Clear search"
    const val LOAD_ERROR_TITLE = "Merchants unavailable"
    const val LOAD_ERROR = "Could not read merchants."
    const val EMPTY_TITLE = "No merchants yet"
    const val EMPTY_MESSAGE =
        "Merchants appear automatically when you save a transaction. You can add an alias " +
            "and category here."
    const val NO_RESULTS_TITLE = "No matching merchants"
    const val NO_RESULTS_MESSAGE = "Try a different name, raw name, or alias."
    const val EDIT_ACTION = "Edit merchant"
    const val UNCATEGORIZED = "Uncategorized"

    const val EDIT_TITLE = "Edit merchant"
    const val NAME_LABEL = "Merchant"
    const val NAME_SUPPORT = "The name comes from transactions and cannot be changed."
    const val ALIAS_LABEL = "Alias (optional)"
    const val ALIAS_SUPPORT = "Shown instead of the merchant name. 120 characters or fewer."
    const val CATEGORY_LABEL = "Category"
    const val CATEGORY_PLACEHOLDER = "Choose a category"
    const val SAVE = "Save changes"
    const val SAVING = "Saving..."
    const val CANCEL = "Cancel"
    const val SAVED_MESSAGE = "Changes saved."
    const val SAVE_ERROR = "Could not save the merchant."

    fun usageLabel(count: Int): String = when {
        count <= 0 -> "No transactions"
        count == 1 -> "1 transaction"
        else -> "$count transactions"
    }

    fun supporting(categoryName: String, transactionCount: Int): String =
        "$categoryName · ${usageLabel(transactionCount)}"

    fun rawLabel(rawName: String): String = "Raw: $rawName"

    fun rowTag(merchantId: String): String = "merchant_row_$merchantId"
}
