package com.expensetracker.data.repository

import com.expensetracker.data.local.ProfileDao
import com.expensetracker.data.local.ProfileEntity
import com.expensetracker.domain.billing.BillingCycleCalculator
import com.expensetracker.domain.model.ProfileType
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

/**
 * Read-only view of a profile as billing needs it. Keeping the billing days
 * nullable makes "set up this card" explicit instead of guessing 1 or 31.
 */
data class InvoiceProfile(
    val id: String,
    val name: String,
    val type: ProfileType,
    val closingDay: Int?,
    val dueDay: Int?,
) {
    val isCredit: Boolean get() = type == ProfileType.CREDIT

    val hasBillingDays: Boolean
        get() = BillingCycleCalculator.isValidDay(closingDay) &&
            BillingCycleCalculator.isValidDay(dueDay)
}

/**
 * Narrow seam for invoice math. It only reads profiles; it never writes a
 * transaction, a profile, or a stored date. The calculator stays in
 * `domain/billing`, so both the filter and the daily reminder use identical
 * rules.
 */
interface InvoiceRepository {

    fun observeProfiles(): Flow<List<InvoiceProfile>>

    suspend fun listProfiles(): List<InvoiceProfile>
}

@Singleton
class RoomInvoiceRepository @Inject constructor(
    private val profileDao: ProfileDao,
) : InvoiceRepository {

    override fun observeProfiles(): Flow<List<InvoiceProfile>> =
        profileDao.observeActive().map { rows -> rows.map { it.toInvoiceProfile() } }

    override suspend fun listProfiles(): List<InvoiceProfile> =
        profileDao.listActive().map { it.toInvoiceProfile() }
}

private fun ProfileEntity.toInvoiceProfile(): InvoiceProfile = InvoiceProfile(
    id = id,
    name = name,
    type = type,
    closingDay = closingDay,
    dueDay = dueDay,
)
