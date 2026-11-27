package com.expensetracker.data.repository

import com.expensetracker.data.local.CategoryDao
import com.expensetracker.data.local.MerchantDao
import com.expensetracker.data.local.ProfileDao
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine

/**
 * One selectable value in the filter sheet, already labelled for display.
 *
 * [iconKey] and [colorHex] are only populated for categories, so the picker can
 * render the same `CategorySwatch` the rest of the app uses. They are user data
 * (the category row), never theme-derived.
 */
data class TransactionFilterOption(
    val id: String,
    val label: String,
    val iconKey: String? = null,
    val colorHex: String? = null,
)

/**
 * The live option lists behind the filter sheet. Nothing here is hard-coded:
 * wallets come from the active profile table (which includes the seeded Cash
 * group), categories from the user-facing category table, and merchants from
 * the local merchant mappings the app created from transactions. Unassigned and
 * "All" are added by the UI because they are not database rows.
 */
data class TransactionFilterOptions(
    val profiles: List<TransactionFilterOption> = emptyList(),
    val categories: List<TransactionFilterOption> = emptyList(),
    val merchants: List<TransactionFilterOption> = emptyList(),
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
    private val profileDao: ProfileDao,
    private val categoryDao: CategoryDao,
    private val merchantDao: MerchantDao,
) : TransactionFilterOptionsStore {

    override fun observeOptions(): Flow<TransactionFilterOptions> = combine(
        profileDao.observeActive(),
        categoryDao.observeActive(),
        merchantDao.observeActive(),
    ) { profiles, categories, merchants ->
        TransactionFilterOptions(
            profiles = profiles.map { TransactionFilterOption(id = it.id, label = it.name) },
            categories = categories.map {
                TransactionFilterOption(
                    id = it.id,
                    label = it.name,
                    iconKey = it.icon,
                    colorHex = it.color,
                )
            },
            // Alias wins over the raw spelling, matching the feed and the
            // Merchants list; the raw name is the fallback.
            merchants = merchants.map {
                TransactionFilterOption(
                    id = it.id,
                    label = it.alias?.takeIf { alias -> alias.isNotBlank() } ?: it.name,
                )
            },
        )
    }
}
