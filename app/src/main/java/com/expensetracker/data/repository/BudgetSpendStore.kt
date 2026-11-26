package com.expensetracker.data.repository

import com.expensetracker.data.local.TransactionDao
import com.expensetracker.domain.model.Category
import java.time.Instant
import kotlinx.coroutines.flow.Flow

/** Debit spend and credit income for one category in one period window. */
data class BudgetSpend(
    val debitMinor: Long,
    val creditMinor: Long,
) {
    companion object {
        val NONE: BudgetSpend = BudgetSpend(debitMinor = 0L, creditMinor = 0L)
    }
}

/**
 * Narrow read seam for budget progress. Keeping the DAO out of the ViewModel
 * and the alert evaluator lets both share exactly one definition of spend.
 */
interface BudgetSpendStore {

    /**
     * Sums the D8 spend window `[fromInstant, toExclusiveInstant)`:
     * debits only, excluding transfers and cash withdrawals, for [categoryId].
     */
    suspend fun spend(
        categoryId: String,
        fromInstant: Instant,
        toExclusiveInstant: Instant,
    ): BudgetSpend

    /** Emits whenever a transaction is inserted or corrected. */
    fun observeSpendRevision(): Flow<Instant?>
}

/**
 * Room-backed implementation. Period boundaries arrive as instants already
 * converted from Africa/Cairo, so SQLite only has to compare epochs.
 */
class RoomBudgetSpendStore(
    private val transactionDao: TransactionDao,
) : BudgetSpendStore {

    override suspend fun spend(
        categoryId: String,
        fromInstant: Instant,
        toExclusiveInstant: Instant,
    ): BudgetSpend {
        val row = transactionDao.budgetSpend(
            categoryId = categoryId,
            fromInstant = fromInstant,
            toExclusiveInstant = toExclusiveInstant,
            excludedCategory = Category.TRANSFER.name,
            excludedCategoryTwo = Category.CASH_WITHDRAWAL.name,
        )
        return BudgetSpend(debitMinor = row.debitMinor, creditMinor = row.creditMinor)
    }

    override fun observeSpendRevision(): Flow<Instant?> =
        transactionDao.observeLastUpdatedAt()
}
