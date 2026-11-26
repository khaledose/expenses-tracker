package com.expensetracker.data.repository

import com.expensetracker.data.local.BudgetDao
import com.expensetracker.data.local.toDomain
import com.expensetracker.data.local.toEntity
import com.expensetracker.domain.model.Budget
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

/**
 * Minimal budget persistence seam. Period math, progress, and UI belong to T13
 * and are deliberately absent here.
 */
interface BudgetRepository {

    fun observeBudgets(): Flow<List<Budget>>

    suspend fun listBudgets(): List<Budget>

    suspend fun findById(id: String): Budget?

    suspend fun findByCategory(categoryId: String): Budget?

    suspend fun insert(budget: Budget)

    suspend fun update(budget: Budget): Boolean

    suspend fun delete(id: String): Boolean

    suspend fun count(): Int
}

class RoomBudgetRepository(
    private val budgetDao: BudgetDao,
) : BudgetRepository {

    override fun observeBudgets(): Flow<List<Budget>> =
        budgetDao.observeAll().map { rows -> rows.map { it.toDomain() } }

    override suspend fun listBudgets(): List<Budget> =
        budgetDao.list().map { it.toDomain() }

    override suspend fun findById(id: String): Budget? = budgetDao.findById(id)?.toDomain()

    override suspend fun findByCategory(categoryId: String): Budget? =
        budgetDao.findByCategory(categoryId)?.toDomain()

    override suspend fun insert(budget: Budget) = budgetDao.insert(budget.toEntity())

    override suspend fun update(budget: Budget): Boolean =
        budgetDao.update(budget.toEntity()) > 0

    override suspend fun delete(id: String): Boolean = budgetDao.deleteById(id) > 0

    override suspend fun count(): Int = budgetDao.count()
}
