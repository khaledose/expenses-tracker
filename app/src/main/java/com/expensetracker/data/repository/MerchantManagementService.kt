package com.expensetracker.data.repository

import com.expensetracker.data.local.CategoryDao
import com.expensetracker.data.local.MerchantDao
import com.expensetracker.data.local.toDomain
import com.expensetracker.data.local.toEntity
import com.expensetracker.domain.model.MerchantValidationError
import com.expensetracker.domain.model.MerchantWriteResult
import java.time.Instant

/**
 * Edits the local, user-owned fields of a merchant mapping.
 *
 * - The merchant `name` and `normalizedName` are never accepted here: identity
 *   comes from the transactions that created the row, so they stay read-only.
 * - The alias is optional and trimmed. An empty or blank alias clears it.
 * - The category must be an active category row, otherwise a later automatic
 *   transaction would point at a tombstoned mapping.
 * - There is no delete action in this round; the tombstone column stays unused.
 *
 * A single-row update makes the alias/category change atomic, and the timestamp
 * moves only when validation succeeds.
 */
class MerchantManagementService(
    private val merchantDao: MerchantDao,
    private val categoryDao: CategoryDao,
) {

    suspend fun update(
        merchantId: String,
        alias: String?,
        categoryId: String?,
        now: Instant = Instant.now(),
    ): MerchantWriteResult {
        val existing = merchantDao.findActive(merchantId)
            ?: return invalid(MerchantValidationError.NOT_FOUND)

        val normalizedAlias = alias?.trim()?.takeIf { it.isNotEmpty() }
        val errors = mutableListOf<MerchantValidationError>()
        if (normalizedAlias != null && normalizedAlias.length > ALIAS_MAX_LENGTH) {
            errors += MerchantValidationError.ALIAS_TOO_LONG
        }
        if (categoryId.isNullOrBlank()) {
            errors += MerchantValidationError.CATEGORY_REQUIRED
        }
        val category = categoryId
            ?.takeIf { it.isNotBlank() }
            ?.let { categoryDao.findById(it) }
            ?.takeIf { it.deletedAt == null }
        if (categoryId != null && categoryId.isNotBlank() && category == null) {
            errors += MerchantValidationError.CATEGORY_NOT_FOUND
        }
        if (errors.isNotEmpty()) {
            return MerchantWriteResult.Invalid(errors.distinct().sortedBy { it.ordinal })
        }

        val updated = existing.toDomain().copy(
            alias = normalizedAlias,
            categoryId = requireNotNull(category).id,
            updatedAt = now,
        )
        if (merchantDao.update(updated.toEntity()) <= 0) {
            return invalid(MerchantValidationError.NOT_FOUND)
        }
        return MerchantWriteResult.Saved(updated)
    }

    private fun invalid(error: MerchantValidationError): MerchantWriteResult =
        MerchantWriteResult.Invalid(listOf(error))

    companion object {
        const val ALIAS_MAX_LENGTH: Int = 120
    }
}
