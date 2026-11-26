package com.expensetracker.data.repository

import com.expensetracker.data.local.CategoryDao
import com.expensetracker.data.local.ProfileDao
import com.expensetracker.data.local.toDomain
import com.expensetracker.domain.model.CategoryRecord
import com.expensetracker.domain.model.Profile
import com.expensetracker.domain.model.ProfileType
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map

/**
 * Picker data for the transaction editor: the live profiles and categories the
 * user may assign. Kept as a narrow seam so the editor ViewModel never touches
 * Room and Compose tests can supply deterministic options.
 */
data class TransactionEditorOptions(
    val profiles: List<Profile> = emptyList(),
    val categories: List<CategoryRecord> = emptyList(),
) {
    /** The seeded Cash profile, which manual entry selects by default. */
    val cashProfileId: String?
        get() = profiles
            .firstOrNull { it.type == ProfileType.CASH && !it.isDeleted }
            ?.id
}

interface TransactionEditorOptionsStore {
    fun observeOptions(): Flow<TransactionEditorOptions>
}

@Singleton
class RoomTransactionEditorOptionsStore @Inject constructor(
    private val profileDao: ProfileDao,
    private val categoryDao: CategoryDao,
) : TransactionEditorOptionsStore {

    override fun observeOptions(): Flow<TransactionEditorOptions> = combine(
        profileDao.observeActive(),
        categoryDao.observeActive(),
    ) { profiles, categories ->
        TransactionEditorOptions(
            profiles = profiles.map { it.toDomain() },
            categories = categories.map { it.toDomain() },
        )
    }
}
