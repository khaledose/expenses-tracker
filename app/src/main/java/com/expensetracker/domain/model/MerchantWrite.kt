package com.expensetracker.domain.model

/**
 * Field-level reasons a merchant edit cannot be saved. The merchant name is
 * read-only in this round: identity comes from the transactions, and only the
 * alias and category are editable.
 */
enum class MerchantValidationError(val message: String) {
    ALIAS_TOO_LONG("Use 120 characters or fewer."),
    CATEGORY_REQUIRED("Choose a category."),
    CATEGORY_NOT_FOUND("That category no longer exists."),
    NOT_FOUND("This merchant no longer exists."),
}

/** Result of editing a merchant's alias and category. */
sealed interface MerchantWriteResult {
    data class Saved(val merchant: Merchant) : MerchantWriteResult

    data class Invalid(val errors: List<MerchantValidationError>) : MerchantWriteResult
}
