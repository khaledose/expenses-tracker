package com.expensetracker.data.repository

import androidx.room.withTransaction
import com.expensetracker.data.local.BudgetDao
import com.expensetracker.data.local.ExpensesDatabase
import com.expensetracker.data.local.toDomain
import com.expensetracker.data.local.toEntity
import com.expensetracker.domain.budget.BudgetValidation
import com.expensetracker.domain.budget.BudgetValidationError
import com.expensetracker.domain.budget.BudgetWriteResult
import com.expensetracker.domain.model.Budget
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

/**
 * Budget persistence plus the D8 product rules: shape validation, an existing
 * category, and one budget per category globally across profiles.
 *
 * Writes return [BudgetWriteResult] instead of throwing, because invalid form
 * input is expected and the screen maps each error back to its field. The
 * duplicate check and the write share one SQLite transaction so two quick saves
 * cannot create two budgets for the same category.
 */
interface BudgetRepository {

    fun observeBudgets(): Flow<List<Budget>>

    suspend fun listBudgets(): List<Budget>

    suspend fun findById(id: String): Budget?

    suspend fun findByCategory(categoryId: String): Budget?

    suspend fun create(budget: Budget): BudgetWriteResult

    suspend fun update(budget: Budget): BudgetWriteResult

    suspend fun delete(id: String): Boolean

    suspend fun count(): Int
}

class RoomBudgetRepository(
    private val database: ExpensesDatabase,
    private val budgetDao: BudgetDao,
) : BudgetRepository {

    override fun observeBudgets(): Flow<List<Budget>> =
        budgetDao.observeAll().map { rows -> rows.map { it.toDomain() } }

    override suspend fun listBudgets(): List<Budget> =
        budgetDao.list().map { it.toDomain() }

    override suspend fun findById(id: String): Budget? = budgetDao.findById(id)?.toDomain()

    override suspend fun findByCategory(categoryId: String): Budget? =
        budgetDao.findByCategory(categoryId)?.toDomain()

    override suspend fun create(budget: Budget): BudgetWriteResult =
        database.withTransaction {
            val errors = validate(budget).toMutableList()
            if (budget.categoryId.isNotBlank() &&
                database.categoryDao().findById(budget.categoryId) == null
            ) {
                errors += BudgetValidationError.CATEGORY_NOT_FOUND
            }
            if (budget.categoryId.isNotBlank() &&
                budgetDao.findByCategory(budget.categoryId) != null
            ) {
                errors += BudgetValidationError.DUPLICATE_CATEGORY
            }
            val distinct = errors.distinct().sortedBy { it.ordinal }
            if (distinct.isNotEmpty()) {
                return@withTransaction BudgetWriteResult.Invalid(distinct)
            }
            budgetDao.insert(budget.toEntity())
            BudgetWriteResult.Saved
        }

    override suspend fun update(budget: Budget): BudgetWriteResult =
        database.withTransaction {
            val errors = validate(budget).toMutableList()
            if (budgetDao.findById(budget.id) == null) {
                return@withTransaction BudgetWriteResult.Invalid(
                    listOf(BudgetValidationError.NOT_FOUND),
                )
            }
            if (budget.categoryId.isNotBlank() &&
                database.categoryDao().findById(budget.categoryId) == null
            ) {
                errors += BudgetValidationError.CATEGORY_NOT_FOUND
            }
            val owner = budgetDao.findByCategory(budget.categoryId)
            if (owner != null && owner.id != budget.id) {
                errors += BudgetValidationError.DUPLICATE_CATEGORY
            }
            val distinct = errors.distinct().sortedBy { it.ordinal }
            if (distinct.isNotEmpty()) {
                return@withTransaction BudgetWriteResult.Invalid(distinct)
            }
            budgetDao.update(budget.toEntity())
            BudgetWriteResult.Saved
        }

    override suspend fun delete(id: String): Boolean = budgetDao.deleteById(id) > 0

    override suspend fun count(): Int = budgetDao.count()

    private fun validate(budget: Budget): List<BudgetValidationError> =
        BudgetValidation.validate(budget)
}
