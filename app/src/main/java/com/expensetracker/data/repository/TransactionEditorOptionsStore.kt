package com.expensetracker.data.repository

import com.expensetracker.data.local.CategoryDao
import com.expensetracker.data.local.MerchantDao
import com.expensetracker.data.local.ProfileDao
import com.expensetracker.data.local.toDomain
import com.expensetracker.domain.model.CategoryRecord
import com.expensetracker.domain.model.Merchant
import com.expensetracker.domain.model.Profile
import com.expensetracker.domain.model.ProfileType
import com.expensetracker.domain.parse.SmsNormalizer
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map

/**
 * Picker data for the transaction editor: the live profiles, categories, and
 * merchant mappings the user may assign. Kept as a narrow seam so the editor
 * ViewModel never touches Room and Compose tests can supply deterministic
 * options.
 *
 * [merchants] is only used for a supporting hint: an explicit category choice
 * still wins for the row and never rewrites the merchant mapping.
 */
data class TransactionEditorOptions(
    val profiles: List<Profile> = emptyList(),
    val categories: List<CategoryRecord> = emptyList(),
    val merchants: List<Merchant> = emptyList(),
) {
    /**
     * The live Cash wallet manual entry selects by default, or null when the
     * Cash group has no wallet (the install default). A null value leaves the
     * draft Unassigned; the form never auto-creates a Cash wallet.
     */
    val cashProfileId: String?
        get() = profiles
            .firstOrNull { it.type == ProfileType.CASH && !it.isDeleted }
            ?.id

    /**
     * The saved category name for a merchant typed into the form, if the
     * normalized name matches an active mapping.
     */
    fun knownMerchantCategoryName(merchantName: String?): String? {
        val normalized = merchantName
            ?.takeIf { it.isNotBlank() }
            ?.let(SmsNormalizer::normalizeMerchant)
            ?: return null
        val merchant = merchants.firstOrNull {
            !it.isDeleted && it.normalizedName == normalized
        } ?: return null
        return categories.firstOrNull { it.id == merchant.categoryId && !it.isDeleted }?.name
    }
}

interface TransactionEditorOptionsStore {
    fun observeOptions(): Flow<TransactionEditorOptions>
}

@Singleton
class RoomTransactionEditorOptionsStore @Inject constructor(
    private val profileDao: ProfileDao,
    private val categoryDao: CategoryDao,
    private val merchantDao: MerchantDao,
) : TransactionEditorOptionsStore {

    override fun observeOptions(): Flow<TransactionEditorOptions> = combine(
        profileDao.observeActive(),
        categoryDao.observeActive(),
        merchantDao.observeActive(),
    ) { profiles, categories, merchants ->
        TransactionEditorOptions(
            profiles = profiles.map { it.toDomain() },
            categories = categories.map { it.toDomain() },
            merchants = merchants.map { it.toDomain() },
        )
    }
}
