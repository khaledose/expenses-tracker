package com.expensetracker.data.repository

import com.expensetracker.data.local.ProfileDao
import com.expensetracker.data.local.ProfileEntity
import com.expensetracker.domain.billing.BillingAnchor
import com.expensetracker.domain.model.ProfileType
import java.time.LocalDate
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

/**
 * Read-only view of a profile as billing needs it. Keeping the anchor dates
 * nullable makes "set up this card" explicit instead of guessing a day.
 */
data class InvoiceProfile(
    val id: String,
    val name: String,
    val type: ProfileType,
    val closingDate: LocalDate?,
    val dueDate: LocalDate?,
) {
    val isCredit: Boolean get() = type == ProfileType.CREDIT

    val hasBillingDates: Boolean
        get() = closingDate != null && dueDate != null && dueDate.isAfter(closingDate)

    /** The validated anchor, or null when the wallet still needs setup. */
    val billingAnchor: BillingAnchor?
        get() {
            val closing = closingDate ?: return null
            val due = dueDate ?: return null
            if (!due.isAfter(closing)) return null
            return BillingAnchor(closingDate = closing, dueDate = due)
        }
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
    closingDate = closingDate,
    dueDate = dueDate,
)
