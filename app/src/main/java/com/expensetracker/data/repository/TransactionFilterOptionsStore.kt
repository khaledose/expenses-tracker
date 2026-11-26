package com.expensetracker.data.repository

import com.expensetracker.data.local.CategoryDao
import com.expensetracker.data.local.ProfileDao
import com.expensetracker.data.local.TransactionDao
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine

/** One selectable value in the filter sheet, already labelled for display. */
data class TransactionFilterOption(
    val id: String,
    val label: String,
)

/**
 * The live option lists behind the filter sheet. Nothing here is hard-coded:
 * banks come from rows that actually exist, profiles from the active profile
 * table (which includes the seeded Cash profile), and categories from the
 * user-facing category table. Unassigned is added by the UI because it is not
 * a database row.
 */
data class TransactionFilterOptions(
    val banks: List<TransactionFilterOption> = emptyList(),
    val profiles: List<TransactionFilterOption> = emptyList(),
    val categories: List<TransactionFilterOption> = emptyList(),
)

/**
 * Narrow read seam so the transactions ViewModel never touches Room and can be
 * unit-tested with a deterministic fake.
 */
interface TransactionFilterOptionsStore {
    fun observeOptions(): Flow<TransactionFilterOptions>
}

@Singleton
class RoomTransactionFilterOptionsStore @Inject constructor(
    private val transactionDao: TransactionDao,
    private val profileDao: ProfileDao,
    private val categoryDao: CategoryDao,
) : TransactionFilterOptionsStore {

    override fun observeOptions(): Flow<TransactionFilterOptions> = combine(
        transactionDao.observeBankIds(),
        profileDao.observeActive(),
        categoryDao.observeActive(),
    ) { banks, profiles, categories ->
        TransactionFilterOptions(
            // A bank id is the stable local key and already the display label.
            banks = banks.map { TransactionFilterOption(id = it, label = it) },
            profiles = profiles.map { TransactionFilterOption(id = it.id, label = it.name) },
            categories = categories.map { TransactionFilterOption(id = it.id, label = it.name) },
        )
    }
}
