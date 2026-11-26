package com.expensetracker.data.repository

import androidx.room.withTransaction
import com.expensetracker.data.local.BudgetDao
import com.expensetracker.data.local.CategoryDao
import com.expensetracker.data.local.ExpensesDatabase
import com.expensetracker.data.local.MerchantDao
import com.expensetracker.data.local.TransactionDao
import com.expensetracker.data.sync.SyncOutboxWriter
import com.expensetracker.domain.model.Category
import com.expensetracker.domain.model.CategoryBudgetDisposition
import com.expensetracker.domain.model.CategoryDeleteResult
import com.expensetracker.domain.model.CategoryValidationError
import java.time.Instant

/**
 * Delete/reassign orchestration for categories.
 *
 * Removing a category can never leave a dangling `categoryId`, so the whole
 * operation is one SQLite transaction:
 *
 * 1. validate the source, the destination, the Other guard, and the budget
 *    disposition;
 * 2. re-queue every transaction still assigned to the source (the outbox rows
 *    are keyed by transaction id, so this must happen before the reassign);
 * 3. move those transactions to the destination in one statement;
 * 4. move every merchant mapping to the destination, so a later automatic row
 *    cannot resurrect the category that is being removed;
 * 5. move the source budget to the destination, or delete it, as confirmed;
 * 6. tombstone the source category and enqueue its tombstone for sync.
 *
 * Any failure returns before a write, and Room rolls the whole block back if a
 * statement throws.
 */
class CategoryManagementService(
    private val database: ExpensesDatabase,
    private val categoryDao: CategoryDao,
    private val transactionDao: TransactionDao,
    private val merchantDao: MerchantDao,
    private val budgetDao: BudgetDao,
    private val syncOutboxWriter: SyncOutboxWriter,
) {

    suspend fun deleteAndReassign(
        categoryId: String,
        destinationId: String?,
        budgetDisposition: CategoryBudgetDisposition,
        now: Instant = Instant.now(),
    ): CategoryDeleteResult = database.withTransaction {
        val source = categoryDao.findById(categoryId)?.takeIf { it.deletedAt == null }
            ?: return@withTransaction invalid(CategoryValidationError.NOT_FOUND)

        // D1: the parser/LLM fallback must always resolve to an active row.
        if (source.systemKey == Category.OTHER.name) {
            return@withTransaction invalid(CategoryValidationError.OTHER_PROTECTED)
        }
        if (destinationId.isNullOrBlank()) {
            return@withTransaction invalid(CategoryValidationError.DESTINATION_REQUIRED)
        }
        if (destinationId == categoryId) {
            return@withTransaction invalid(CategoryValidationError.DESTINATION_SAME)
        }
        categoryDao.findById(destinationId)?.takeIf { it.deletedAt == null }
            ?: return@withTransaction invalid(CategoryValidationError.DESTINATION_NOT_FOUND)

        val sourceBudget = budgetDao.findByCategory(categoryId)
        val destinationBudget = budgetDao.findByCategory(destinationId)
        if (sourceBudget != null &&
            budgetDisposition == CategoryBudgetDisposition.MOVE_TO_DESTINATION &&
            destinationBudget != null
        ) {
            // One budget per category: moving would create a duplicate. The UI
            // asks the user to delete the source budget instead.
            return@withTransaction invalid(CategoryValidationError.DESTINATION_BUDGET_EXISTS)
        }

        syncOutboxWriter.requeueTransactionsForCategory(categoryId, now)
        val moved = transactionDao.reassignCategory(
            categoryId = categoryId,
            destinationId = destinationId,
            updatedAt = now,
        )
        // Merchant mappings are local-only and are not synced, so this needs no
        // outbox work. Moving them here keeps future automatic rows from
        // pointing at the tombstoned category.
        merchantDao.reassignCategory(
            categoryId = categoryId,
            destinationId = destinationId,
            now = now,
        )

        var budgetMoved = false
        var budgetDeleted = false
        if (sourceBudget != null) {
            when (budgetDisposition) {
                CategoryBudgetDisposition.MOVE_TO_DESTINATION -> {
                    budgetDao.update(
                        sourceBudget.copy(categoryId = destinationId, updatedAt = now),
                    )
                    budgetMoved = true
                }

                CategoryBudgetDisposition.DELETE -> {
                    budgetDao.deleteById(sourceBudget.id)
                    budgetDeleted = true
                }
            }
        }

        if (categoryDao.softDelete(categoryId, deletedAt = now, updatedAt = now) <= 0) {
            return@withTransaction invalid(CategoryValidationError.NOT_FOUND)
        }
        syncOutboxWriter.enqueueCategory(categoryId, now)

        CategoryDeleteResult.Deleted(
            transactionsMoved = moved,
            budgetMoved = budgetMoved,
            budgetDeleted = budgetDeleted,
        )
    }

    private fun invalid(error: CategoryValidationError): CategoryDeleteResult =
        CategoryDeleteResult.Invalid(listOf(error))
}
