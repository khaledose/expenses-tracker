package com.expensetracker.domain.model

import com.expensetracker.domain.billing.BillingAnchor
import java.time.Instant
import java.time.LocalDate

/**
 * A card, account, wallet, or the built-in Cash wallet. Every profile belongs
 * to one top-level [ProfileGroup] through [groupId]. `last4` is an identifier,
 * never a display name, and is unique per group while the row is alive
 * (enforced by [com.expensetracker.data.repository.ProfileRepository], not a
 * unique index: soft-deleted rows must not block re-creation).
 *
 * [closingDate] and [dueDate] are the credit-card statement anchor and are
 * only meaningful for [ProfileType.CREDIT]. Both are null together for
 * non-credit wallets and for a credit wallet that still needs setup.
 */
data class Profile(
    val id: String,
    val groupId: String,
    val type: ProfileType,
    val name: String,
    val bankId: String?,
    val last4: String?,
    val closingDate: LocalDate?,
    val dueDate: LocalDate?,
    val autoCreated: Boolean,
    val needsSetup: Boolean,
    val createdAt: Instant,
    val updatedAt: Instant,
    val deletedAt: Instant? = null,
) {
    val isCash: Boolean get() = type == ProfileType.CASH

    val isDeleted: Boolean get() = deletedAt != null

    /** The billing anchor when both dates are present and the due date is after the close. */
    val billingAnchor: BillingAnchor?
        get() = closingDate?.let { closing ->
            dueDate?.takeIf { due -> due.isAfter(closing) }?.let { due ->
                BillingAnchor(closingDate = closing, dueDate = due)
            }
        }
}
