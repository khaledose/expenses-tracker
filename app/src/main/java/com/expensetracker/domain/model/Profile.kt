package com.expensetracker.domain.model

import com.expensetracker.domain.billing.BillingAnchor
import java.time.Instant

/**
 * A card, account, wallet, or the built-in Cash wallet. Every profile belongs
 * to one top-level [ProfileGroup] through [groupId]. `last4` is an identifier,
 * never a display name, and is unique per group while the row is alive
 * (enforced by [com.expensetracker.data.repository.ProfileRepository], not a
 * unique index: soft-deleted rows must not block re-creation).
 *
 * [billingStartDay] and [billingCycleDays] are the credit-card statement
 * anchor and are only meaningful for [ProfileType.CREDIT]. Both are null
 * together for non-credit wallets and for a credit wallet that still needs
 * setup. [billingAnchor] applies the range and presence rules.
 */
data class Profile(
    val id: String,
    val groupId: String,
    val type: ProfileType,
    val name: String,
    val bankId: String?,
    val last4: String?,
    val billingStartDay: Int?,
    val billingCycleDays: Int?,
    val autoCreated: Boolean,
    val needsSetup: Boolean,
    val createdAt: Instant,
    val updatedAt: Instant,
    val deletedAt: Instant? = null,
) {
    val isCash: Boolean get() = type == ProfileType.CASH

    val isDeleted: Boolean get() = deletedAt != null

    /** The billing anchor when both inputs are present and in range. */
    val billingAnchor: BillingAnchor?
        get() {
            val startDay = billingStartDay ?: return null
            val cycleDays = billingCycleDays ?: return null
            return BillingAnchor(startDay = startDay, cycleDays = cycleDays)
                .takeIf { it.isValid }
        }
}
