package com.expensetracker.ui.merchants

import com.expensetracker.domain.model.CategoryRecord
import com.expensetracker.domain.model.Merchant
import java.util.Locale

/**
 * One flat row in the Merchants list, formatted once per data emission.
 * [displayName] is the alias when present, otherwise the raw merchant name.
 */
data class MerchantRowDisplay(
    val id: String,
    val name: String,
    val alias: String?,
    val categoryId: String,
    val categoryName: String,
    val transactionCount: Int,
) {
    val displayName: String get() = alias?.trim()?.takeIf { it.isNotEmpty() } ?: name

    /** True when an alias is shown, so the raw name needs its own line. */
    val showsRawName: Boolean get() = displayName != name

    val supporting: String get() = MerchantsText.supporting(categoryName, transactionCount)

    val rawLabel: String get() = MerchantsText.rawLabel(name)

    val testTag: String get() = MerchantsText.rowTag(id)

    /** Case-insensitive match across the display name, raw name, and alias. */
    fun matches(query: String): Boolean {
        val needle = query.trim()
        if (needle.isEmpty()) return true
        return name.contains(needle, ignoreCase = true) ||
            alias?.contains(needle, ignoreCase = true) == true ||
            displayName.contains(needle, ignoreCase = true)
    }
}

/**
 * Edit form state. The merchant name is read-only display data; [alias] holds
 * the editable text and [categoryId] the picker selection. Errors render inline
 * next to their field.
 */
data class MerchantEditState(
    val merchantId: String,
    val name: String,
    val alias: String = "",
    val categoryId: String? = null,
    val aliasError: String? = null,
    val categoryError: String? = null,
    val generalError: String? = null,
) {
    fun withErrorsCleared(): MerchantEditState = copy(
        aliasError = null,
        categoryError = null,
        generalError = null,
    )
}

/** Whole-surface state for the Merchants destination. */
data class MerchantsUiState(
    val loading: Boolean = true,
    val query: String = "",
    /** Every active merchant, used to prefill an edit without re-reading. */
    val merchants: List<Merchant> = emptyList(),
    val categories: List<CategoryRecord> = emptyList(),
    /** Filtered and sorted rows for the current [query]. */
    val rows: List<MerchantRowDisplay> = emptyList(),
    val edit: MerchantEditState? = null,
    val saving: Boolean = false,
    val loadError: String? = null,
    val message: String? = null,
) {
    val isEmpty: Boolean get() = !loading && loadError == null && merchants.isEmpty()

    val hasNoSearchResults: Boolean
        get() = !loading && loadError == null && merchants.isNotEmpty() && rows.isEmpty()
}

/**
 * Pure filtering/sorting used by the ViewModel and the Compose state holder:
 * case-insensitive search, alias-first display names, stable alphabetical order.
 */
fun buildMerchantRows(
    merchants: List<Merchant>,
    categories: List<CategoryRecord>,
    usageCounts: Map<String, Int>,
    query: String,
): List<MerchantRowDisplay> {
    val categoryNames = categories.associate { it.id to it.name }
    return merchants
        .map { merchant ->
            MerchantRowDisplay(
                id = merchant.id,
                name = merchant.name,
                alias = merchant.alias,
                categoryId = merchant.categoryId,
                categoryName = categoryNames[merchant.categoryId]
                    ?: MerchantsText.UNCATEGORIZED,
                transactionCount = usageCounts[merchant.id] ?: 0,
            )
        }
        .filter { it.matches(query) }
        .sortedWith(
            compareBy(
                { it.displayName.lowercase(Locale.ROOT) },
                { it.name.lowercase(Locale.ROOT) },
                { it.id },
            ),
        )
}
